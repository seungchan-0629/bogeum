package com.bogeum.domain.notification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.UUID;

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

import com.bogeum.common.enums.NotificationRefType;
import com.bogeum.common.enums.NotificationType;
import com.bogeum.common.enums.Role;
import com.bogeum.domain.movein.MoveInDefectPhotoUploadedEvent;
import com.bogeum.domain.notification.model.Notification;
import com.bogeum.domain.notification.model.NotificationDto;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;

/**
 * 입주 하자 사진 저장이 확정되면 계약 임대인에게 알림이 생기는지 H2로 확인한다 (NOTIFY_017).
 * 사건을 알리는 쪽은 MoveInServiceTest에서 보고, 여기서는 사건을 받은 뒤를 본다.
 * 저장 확정 뒤에 도는 리스너까지 보려고 테스트 트랜잭션 없이 실행하고 끝나면 지운다
 */
@DataJpaTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:bogeum-movein-notification-test;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.datasource.username=sa", "spring.datasource.password=",
	"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ NotificationService.class, NotificationEventListener.class, NotificationPublisher.class })
class MoveInNotificationCreateTest {

	private static final String ADDRESS = "서울특별시 마포구 월드컵로 61";
	private static final Long CONTRACT_ID = 4L;

	@Autowired
	private ApplicationEventPublisher eventPublisher;
	@Autowired
	private PlatformTransactionManager transactionManager;
	@Autowired
	private NotificationRepository notificationRepository;
	@Autowired
	private UserRepository userRepository;
	@MockitoBean
	private SimpUserRegistry simpUserRegistry;
	@MockitoBean
	private SimpMessagingTemplate messagingTemplate;

	private User landlord;

	@BeforeEach
	void setUp() {
		landlord = user("박임대");
	}

	@AfterEach
	void tearDown() {
		notificationRepository.deleteAll();
		userRepository.deleteAll();
	}

	@Test
	@DisplayName("하자 사진 저장이 확정되면 임대인에게 임차인 이름·주소·장 수가 담긴 안 읽은 알림이 계약을 가리키며 생긴다")
	void createsDefectPhotoNotificationForLandlord() {
		commit(new MoveInDefectPhotoUploadedEvent(CONTRACT_ID, landlord.getUserId(), "최세입", ADDRESS, 3));

		Notification notification = onlyNotification();
		assertEquals(landlord.getUserId(), notification.getUser().getUserId());
		assertEquals(NotificationType.DEFECT_PHOTO_UPLOADED, notification.getType());
		assertEquals("입주 하자 사진 등록", notification.getTitle());
		assertEquals("최세입님이 서울특별시 마포구 월드컵로 61 매물의 입주 하자 사진 3장을 올렸어요.", notification.getBody());
		assertEquals(NotificationRefType.CONTRACT, notification.getRefType());
		assertEquals(CONTRACT_ID, notification.getRefId());
		assertNull(notification.getReadAt());
	}

	@Test
	@DisplayName("여러 번 올리면 올릴 때마다 새 알림이 생기고, 바뀐 안 읽은 알림 수를 임대인에게 보낸다")
	void createsNotificationPerUpload() {
		commit(new MoveInDefectPhotoUploadedEvent(CONTRACT_ID, landlord.getUserId(), "최세입", ADDRESS, 1));
		commit(new MoveInDefectPhotoUploadedEvent(CONTRACT_ID, landlord.getUserId(), "최세입", ADDRESS, 2));

		assertEquals(2, notificationRepository.count());
		verify(messagingTemplate).convertAndSendToUser(eq(String.valueOf(landlord.getUserId())), eq("/queue/notifications"),
			argThat(payload -> ((NotificationDto.UnreadCountResponse) payload).getUnreadCount() == 2L));
	}

	@Test
	@DisplayName("사진 저장이 되돌려지면 알림을 만들지 않는다")
	void skipsWhenRolledBack() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			eventPublisher.publishEvent(new MoveInDefectPhotoUploadedEvent(CONTRACT_ID, landlord.getUserId(), "최세입",
				ADDRESS, 1));
			status.setRollbackOnly();
		});

		assertEquals(0, notificationRepository.count());
	}

	// 실제 사진 올리기처럼 트랜잭션 안에서 사건을 알리고 확정한다
	private void commit(Object event) {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> eventPublisher.publishEvent(event));
	}

	private Notification onlyNotification() {
		List<Notification> notifications = notificationRepository.findAll();
		assertEquals(1, notifications.size());
		return notifications.get(0);
	}

	private User user(String name) {
		return userRepository.saveAndFlush(User.builder().email(UUID.randomUUID() + "@example.com").passwordHash("hash")
			.name(name).phone("010" + (int) (Math.random() * 100_000_000)).role(Role.USER).build());
	}
}
