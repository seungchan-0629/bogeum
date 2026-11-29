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

import com.bogeum.common.enums.AsStatus;
import com.bogeum.common.enums.NotificationRefType;
import com.bogeum.common.enums.NotificationType;
import com.bogeum.common.enums.Role;
import com.bogeum.domain.aftersales.AfterSalesCommentCreatedEvent;
import com.bogeum.domain.aftersales.AfterSalesRequestCreatedEvent;
import com.bogeum.domain.aftersales.AfterSalesStatusChangedEvent;
import com.bogeum.domain.notification.model.Notification;
import com.bogeum.domain.notification.model.NotificationDto;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;

/**
 * AS 접수·답변·처리 상태 사건이 확정되면 임대인·임차인에게 알림이 생기는지 H2로 확인한다 (NOTIFY_015, NOTIFY_016).
 * 사건을 알리는 쪽은 AfterSalesServiceTest에서 보고, 여기서는 사건을 받은 뒤를 본다.
 * 저장 확정 뒤에 도는 리스너까지 보려고 테스트 트랜잭션 없이 실행하고 끝나면 지운다
 */
@DataJpaTest(properties = {
	"spring.datasource.url=jdbc:h2:mem:bogeum-as-notification-test;MODE=MySQL;NON_KEYWORDS=USER;DB_CLOSE_DELAY=-1",
	"spring.datasource.driver-class-name=org.h2.Driver",
	"spring.datasource.username=sa", "spring.datasource.password=",
	"spring.jpa.hibernate.ddl-auto=create-drop", "spring.sql.init.mode=never"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({ NotificationService.class, NotificationEventListener.class, NotificationPublisher.class })
class AfterSalesNotificationCreateTest {

	private static final String ADDRESS = "서울특별시 마포구 월드컵로 61";
	private static final Long AS_REQUEST_ID = 70L;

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
	private User tenant;

	@BeforeEach
	void setUp() {
		landlord = user("박임대");
		tenant = user("최세입");
	}

	@AfterEach
	void tearDown() {
		notificationRepository.deleteAll();
		userRepository.deleteAll();
	}

	@Test
	@DisplayName("AS 접수가 확정되면 임대인에게 임차인 이름과 주소가 담긴 안 읽은 알림이 생긴다")
	void createsRequestedNotificationForLandlord() {
		commit(new AfterSalesRequestCreatedEvent(AS_REQUEST_ID, landlord.getUserId(), "최세입", ADDRESS));

		Notification notification = onlyNotification();
		assertEquals(landlord.getUserId(), notification.getUser().getUserId());
		assertEquals(NotificationType.AS_REQUESTED, notification.getType());
		assertEquals("새 AS 요청", notification.getTitle());
		assertEquals("최세입님이 서울특별시 마포구 월드컵로 61 매물에 AS를 요청했어요.", notification.getBody());
		assertEquals(NotificationRefType.AS_REQUEST, notification.getRefType());
		assertEquals(AS_REQUEST_ID, notification.getRefId());
		assertNull(notification.getReadAt());
	}

	@Test
	@DisplayName("답변 댓글이 확정되면 임차인에게 댓글 내용 없이 답변 알림이 생긴다")
	void createsCommentNotificationForTenant() {
		commit(new AfterSalesCommentCreatedEvent(AS_REQUEST_ID, tenant.getUserId(), ADDRESS));

		Notification notification = onlyNotification();
		assertEquals(tenant.getUserId(), notification.getUser().getUserId());
		assertEquals(NotificationType.AS_ANSWERED, notification.getType());
		assertEquals("AS 요청 답변", notification.getTitle());
		assertEquals("서울특별시 마포구 월드컵로 61 매물 AS 요청에 답변이 달렸어요.", notification.getBody());
		assertEquals(NotificationRefType.AS_REQUEST, notification.getRefType());
		assertEquals(AS_REQUEST_ID, notification.getRefId());
	}

	@Test
	@DisplayName("처리 상태가 바뀌면 임차인에게 바뀐 상태 이름을 담아 알린다")
	void createsStatusNotificationForTenant() {
		commit(new AfterSalesStatusChangedEvent(AS_REQUEST_ID, tenant.getUserId(), ADDRESS, AsStatus.IN_PROGRESS));

		Notification notification = onlyNotification();
		assertEquals(tenant.getUserId(), notification.getUser().getUserId());
		assertEquals(NotificationType.AS_ANSWERED, notification.getType());
		assertEquals("AS 처리 상태 변경", notification.getTitle());
		assertEquals("서울특별시 마포구 월드컵로 61 매물 AS 요청이 '처리 중' 상태로 바뀌었어요.", notification.getBody());
		assertEquals(NotificationRefType.AS_REQUEST, notification.getRefType());
		assertEquals(AS_REQUEST_ID, notification.getRefId());
	}

	@Test
	@DisplayName("알림이 생기면 확정된 뒤 받는 사람에게 바뀐 안 읽은 알림 수를 보낸다")
	void publishesUnreadCount() {
		commit(new AfterSalesCommentCreatedEvent(AS_REQUEST_ID, tenant.getUserId(), ADDRESS));

		verify(messagingTemplate).convertAndSendToUser(eq(String.valueOf(tenant.getUserId())), eq("/queue/notifications"),
			argThat(payload -> ((NotificationDto.UnreadCountResponse) payload).getUnreadCount() == 1L));
	}

	@Test
	@DisplayName("AS 쪽 저장이 되돌려지면 알림을 만들지 않는다")
	void skipsWhenRolledBack() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			eventPublisher.publishEvent(new AfterSalesRequestCreatedEvent(AS_REQUEST_ID, landlord.getUserId(), "최세입",
				ADDRESS));
			eventPublisher.publishEvent(new AfterSalesStatusChangedEvent(AS_REQUEST_ID, tenant.getUserId(), ADDRESS,
				AsStatus.COMPLETED));
			status.setRollbackOnly();
		});

		assertEquals(0, notificationRepository.count());
	}

	// 실제 접수·댓글·상태 변경처럼 트랜잭션 안에서 사건을 알리고 확정한다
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
