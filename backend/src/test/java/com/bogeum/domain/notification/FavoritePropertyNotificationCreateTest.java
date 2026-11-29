package com.bogeum.domain.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.bogeum.common.enums.FavoriteChangeType;
import com.bogeum.common.enums.LeaseType;
import com.bogeum.common.enums.NotificationRefType;
import com.bogeum.common.enums.NotificationType;
import com.bogeum.common.enums.PropertyStatus;
import com.bogeum.common.enums.Role;
import com.bogeum.domain.favorite.FavoriteRepository;
import com.bogeum.domain.favorite.model.Favorite;
import com.bogeum.domain.notification.model.Notification;
import com.bogeum.domain.notification.model.NotificationDto;
import com.bogeum.domain.property.FavoritePropertyChangedEvent;
import com.bogeum.domain.property.PropertyRepository;
import com.bogeum.domain.property.model.Property;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;

/**
 * 관심 매물 변동 사건이 확정되면 그 매물을 담은 사람에게만 알림이 생기는지 H2로 확인한다 (NOTIFY_020).
 * 사건을 알리는 쪽은 MyPropertyUpdateTest·MyPropertyDeleteTest·ContractServiceTest에서 보고, 여기서는 사건을 받은 뒤를 본다.
 * 저장 확정 뒤에 도는 리스너까지 보려고 테스트 트랜잭션 없이 실행하고 끝나면 지운다
 */
@DataJpaTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:bogeum-favorite-notification-test;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.datasource.username=sa", "spring.datasource.password=",
	"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ NotificationService.class, NotificationEventListener.class, NotificationPublisher.class })
class FavoritePropertyNotificationCreateTest {

	private static final String ADDRESS = "서울특별시 마포구 월드컵로 61";

	@Autowired
	private ApplicationEventPublisher eventPublisher;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private NotificationRepository notificationRepository;
	@Autowired
	private FavoriteRepository favoriteRepository;
	@Autowired
	private PropertyRepository propertyRepository;
	@Autowired
	private UserRepository userRepository;
	@MockitoBean
	private SimpUserRegistry simpUserRegistry;
	@MockitoBean
	private SimpMessagingTemplate messagingTemplate;

	private User seip;
	private User choi;
	private User stranger;
	private Property property;

	@BeforeEach
	void setUp() {
		seip = user("세입자");
		choi = user("최세입");
		stranger = user("남세입");
		property = propertyRepository.saveAndFlush(Property.builder().landlord(user("박임대")).leaseType(LeaseType.JEONSE)
			.deposit(BigDecimal.valueOf(300_000_000)).roadAddress(ADDRESS).propertyStatus(PropertyStatus.ACTIVE).build());
		Property other = propertyRepository.saveAndFlush(Property.builder().landlord(user("오임대")).leaseType(LeaseType.JEONSE)
			.deposit(BigDecimal.valueOf(200_000_000)).roadAddress("서울특별시 강남구 도곡로 116")
			.propertyStatus(PropertyStatus.ACTIVE).build());
		favoriteRepository.saveAndFlush(Favorite.builder().user(seip).property(property).build());
		favoriteRepository.saveAndFlush(Favorite.builder().user(choi).property(property).build());
		// 다른 매물만 담은 사람은 받지 않는다
		favoriteRepository.saveAndFlush(Favorite.builder().user(stranger).property(other).build());
	}

	@AfterEach
	void tearDown() {
		notificationRepository.deleteAll();
		favoriteRepository.deleteAll();
		propertyRepository.deleteAll();
		userRepository.deleteAll();
	}

	@Test
	@DisplayName("가격이 바뀌면 그 매물을 담은 사람 모두에게 안 읽은 가격 변경 알림이 생긴다")
	void createsPriceChangedNotifications() {
		change(FavoriteChangeType.PRICE_CHANGED, null);

		List<Notification> notifications = notificationRepository.findAll();
		assertEquals(Set.of(seip.getUserId(), choi.getUserId()), recipients(notifications));
		for (Notification notification : notifications) {
			assertEquals(NotificationType.FAVORITE_CHANGED, notification.getType());
			assertEquals("관심 매물 가격 변경", notification.getTitle());
			assertEquals("서울특별시 마포구 월드컵로 61 매물의 가격이 바뀌었어요.", notification.getBody());
			assertEquals(NotificationRefType.PROPERTY, notification.getRefType());
			assertEquals(property.getPropertyId(), notification.getRefId());
			assertNull(notification.getReadAt());
		}
	}

	@Test
	@DisplayName("삭제와 계약 체결은 각각의 문구로 알리고, 계약한 임차인은 자기 계약 알림을 받지 않는다")
	void createsDeletedAndContractedNotifications() {
		change(FavoriteChangeType.DELETED, null);
		assertEquals(List.of("서울특별시 마포구 월드컵로 61 매물이 삭제됐어요."), bodies("관심 매물 삭제"));
		assertEquals(2, notificationRepository.count());

		change(FavoriteChangeType.CONTRACTED, seip.getUserId());
		List<Notification> contracted = notificationRepository.findAll().stream()
			.filter(notification -> notification.getTitle().equals("관심 매물 계약 완료")).toList();
		assertEquals(Set.of(choi.getUserId()), recipients(contracted));
		assertEquals("서울특별시 마포구 월드컵로 61 매물의 계약이 체결됐어요.", contracted.get(0).getBody());
	}

	@Test
	@DisplayName("알림이 생기면 확정된 뒤 받는 사람마다 바뀐 안 읽은 알림 수를 보낸다")
	void publishesUnreadCount() {
		change(FavoriteChangeType.PRICE_CHANGED, null);

		for (User user : List.of(seip, choi)) {
			verify(messagingTemplate).convertAndSendToUser(eq(String.valueOf(user.getUserId())), eq("/queue/notifications"),
				argThat(payload -> ((NotificationDto.UnreadCountResponse) payload).getUnreadCount() == 1L));
		}
	}

	@Test
	@DisplayName("매물 쪽 저장이 되돌려지면 알림을 만들지 않는다")
	void skipsWhenRolledBack() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			eventPublisher.publishEvent(new FavoritePropertyChangedEvent(property.getPropertyId(), ADDRESS,
				FavoriteChangeType.DELETED, null));
			status.setRollbackOnly();
		});

		assertEquals(0, notificationRepository.count());
		assertTrue(favoriteRepository.count() > 0);
	}

	// 실제 수정·삭제·계약처럼 트랜잭션 안에서 사건을 알리고 확정한다
	private void change(FavoriteChangeType changeType, Long excludedUserId) {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> eventPublisher.publishEvent(
			new FavoritePropertyChangedEvent(property.getPropertyId(), ADDRESS, changeType, excludedUserId)));
	}

	private Set<Long> recipients(List<Notification> notifications) {
		return notifications.stream().map(notification -> notification.getUser().getUserId()).collect(Collectors.toSet());
	}

	private List<String> bodies(String title) {
		return notificationRepository.findAll().stream()
			.filter(notification -> notification.getTitle().equals(title))
			.map(Notification::getBody)
			.distinct()
			.toList();
	}

	private User user(String name) {
		return userRepository.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").passwordHash("hash")
			.name(name).phone("010" + (int) (Math.random() * 100_000_000)).role(Role.USER).build());
	}
}
