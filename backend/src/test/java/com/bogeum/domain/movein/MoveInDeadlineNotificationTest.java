package com.bogeum.domain.movein;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.bogeum.common.enums.LeaseType;
import com.bogeum.common.enums.NotificationRefType;
import com.bogeum.common.enums.NotificationType;
import com.bogeum.common.enums.PropertyStatus;
import com.bogeum.common.enums.Role;
import com.bogeum.domain.contract.ContractRepository;
import com.bogeum.domain.contract.model.Contract;
import com.bogeum.domain.movein.model.MoveInDefectPhoto;
import com.bogeum.domain.notification.NotificationPublisher;
import com.bogeum.domain.notification.NotificationRepository;
import com.bogeum.domain.notification.NotificationService;
import com.bogeum.domain.notification.model.Notification;
import com.bogeum.domain.property.PropertyRepository;
import com.bogeum.domain.property.model.Property;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;

/**
 * 입주 하자 사진 마감 하루 전 안내가 사진을 안 올린 계약의 임차인에게만 한 번 가는지 H2로 확인한다 (NOTIFY_018).
 * 알림은 계약마다 새 트랜잭션에서 저장돼서 테스트 트랜잭션 없이 실행하고 끝나면 지운다
 */
@DataJpaTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:bogeum-movein-deadline-test;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.datasource.username=sa", "spring.datasource.password=",
	"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ MoveInDeadlineScheduler.class, NotificationService.class, NotificationPublisher.class })
class MoveInDeadlineNotificationTest {

	private static final String ADDRESS = "서울특별시 마포구 월드컵로 61";
	// 오늘이 12-18이면 마감은 12-19, 대상 계약일은 12-12다
	private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

	@Autowired
	private MoveInDeadlineScheduler scheduler;
	@Autowired
	private NotificationRepository notificationRepository;
	@Autowired
	private MoveInRepository moveInRepository;
	@Autowired
	private ContractRepository contractRepository;
	@Autowired
	private PropertyRepository propertyRepository;
	@Autowired
	private UserRepository userRepository;
	@MockitoBean
	private SimpUserRegistry simpUserRegistry;
	@MockitoBean
	private SimpMessagingTemplate messagingTemplate;

	private User landlord;
	private User agent;

	@BeforeEach
	void setUp() {
		landlord = user("박임대", Role.USER);
		agent = user("김중개", Role.AGENT);
	}

	@AfterEach
	void tearDown() {
		notificationRepository.deleteAll();
		moveInRepository.deleteAll();
		contractRepository.deleteAll();
		propertyRepository.deleteAll();
		userRepository.deleteAll();
	}

	@Test
	@DisplayName("내일이 마감이고 사진을 안 올린 계약의 임차인에게만 마감일이 담긴 안 읽은 알림이 계약을 가리키며 생긴다")
	void notifiesTenantWithoutPhotoOneDayBeforeDeadline() {
		User tenant = user("최세입", Role.USER);
		Contract target = contract(tenant, LocalDateTime.of(2026, 12, 12, 15, 30));
		// 이미 사진을 올린 계약, 마감이 오늘이거나 모레인 계약은 대상이 아니다
		Contract uploaded = contract(user("이세입", Role.USER), LocalDateTime.of(2026, 12, 12, 0, 0));
		moveInRepository.saveAndFlush(MoveInDefectPhoto.builder().contract(uploaded).uploadedBy(uploaded.getTenant())
			.fileKey("movein-defect-photos/key.jpg").caption("현관 문 긁힘").build());
		contract(user("정세입", Role.USER), LocalDateTime.of(2026, 12, 11, 23, 59));
		contract(user("한세입", Role.USER), LocalDateTime.of(2026, 12, 13, 0, 0));

		scheduler.notifyDeadline(TODAY);

		List<Notification> notifications = notificationRepository.findAll();
		assertEquals(1, notifications.size());
		Notification notification = notifications.get(0);
		assertEquals(tenant.getUserId(), notification.getUser().getUserId());
		assertEquals(NotificationType.DEFECT_PHOTO_DEADLINE, notification.getType());
		assertEquals("입주 하자 사진 기한 임박", notification.getTitle());
		assertEquals("서울특별시 마포구 월드컵로 61 매물의 입주 하자 사진은 12월 19일까지 올릴 수 있어요.", notification.getBody());
		assertEquals(NotificationRefType.CONTRACT, notification.getRefType());
		assertEquals(target.getContractId(), notification.getRefId());
		assertNull(notification.getReadAt());
	}

	@Test
	@DisplayName("같은 날 두 번 돌아도 한 계약에 안내는 하나만 생긴다")
	void notifiesOncePerContract() {
		contract(user("최세입", Role.USER), LocalDateTime.of(2026, 12, 12, 9, 0));

		scheduler.notifyDeadline(TODAY);
		scheduler.notifyDeadline(TODAY);

		assertEquals(1, notificationRepository.count());
	}

	private Contract contract(User tenant, LocalDateTime contractedAt) {
		Property property = propertyRepository.saveAndFlush(Property.builder().landlord(landlord).agent(agent)
			.leaseType(LeaseType.JEONSE).deposit(BigDecimal.valueOf(300_000_000)).roadAddress(ADDRESS)
			.propertyStatus(PropertyStatus.CONTRACTED).build());
		return contractRepository.saveAndFlush(Contract.builder().property(property).landlord(landlord).tenant(tenant)
			.agent(agent).leaseType(LeaseType.JEONSE).deposit(BigDecimal.valueOf(300_000_000)).monthlyRent(BigDecimal.ZERO)
			.startAt(contractedAt.plusDays(14)).endAt(contractedAt.plusYears(2)).brokerageFee(BigDecimal.valueOf(1_200_000))
			.contractedAt(contractedAt).build());
	}

	private User user(String name, Role role) {
		return userRepository.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").passwordHash("hash")
			.name(name).phone("010" + (int) (Math.random() * 100_000_000)).role(role).build());
	}
}
