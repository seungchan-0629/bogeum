package com.bogeum.domain.notification;

import java.time.LocalDate;
import java.util.List;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.bogeum.common.enums.AsStatus;
import com.bogeum.common.enums.FavoriteChangeType;
import com.bogeum.common.enums.MessageType;
import com.bogeum.common.enums.NotificationRefType;
import com.bogeum.common.enums.NotificationType;
import com.bogeum.domain.favorite.FavoriteRepository;
import com.bogeum.domain.notification.model.Notification;
import com.bogeum.domain.notification.model.NotificationDto;
import com.bogeum.domain.user.UserRepository;
import com.bogeum.domain.user.model.User;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class NotificationService {

	private static final String CHAT_MESSAGE_TITLE = "새 메시지";
	private static final String BROKERAGE_REQUESTED_TITLE = "새 중개 신청";
	private static final String AS_REQUESTED_TITLE = "새 AS 요청";
	private static final String AS_ANSWERED_TITLE = "AS 요청 답변";
	private static final String AS_STATUS_CHANGED_TITLE = "AS 처리 상태 변경";
	private static final String DEFECT_PHOTO_UPLOADED_TITLE = "입주 하자 사진 등록";
	private static final String DEFECT_PHOTO_DEADLINE_TITLE = "입주 하자 사진 기한 임박";
	private static final int CHAT_PREVIEW_MAX_LENGTH = 100;
	private static final int MAX_PAGE_SIZE = 20;

	private final NotificationRepository notificationRepository;
	private final UserRepository userRepository;
	private final FavoriteRepository favoriteRepository;
	private final ApplicationEventPublisher eventPublisher;

	/** 알림 한 건을 만든다. 각 기능의 알림은 이 메서드로 만든다 (NOTIFY_001) */
	@Transactional
	public Notification createNotification(User user, NotificationType type, String title, String body,
			NotificationRefType refType, Long refId) {
		Notification notification = notificationRepository.save(Notification.create(user, type, title, body, refType, refId));
		publishUnreadCount(user.getUserId());
		return notification;
	}

	/**
	 * 채팅방을 보고 있지 않은 상대에게 새 메시지 알림을 만든다 (CHAT_008, NOTIFY_023).
	 * 같은 방의 안 읽은 알림은 하나만 두려고 지우고 최신 메시지로 새로 만들어 맨 위에 오게 한다.
	 * 메시지 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createChatMessageNotification(Long recipientId, Long senderId, Long chatRoomId, MessageType messageType,
			String content) {
		notificationRepository.deleteAll(unreadChatNotifications(recipientId, chatRoomId));
		User sender = userRepository.findById(senderId).orElseThrow();
		String preview = messageType == MessageType.IMAGE ? "사진을 보냈어요." : content.strip();
		if (preview.length() > CHAT_PREVIEW_MAX_LENGTH) {
			preview = preview.substring(0, CHAT_PREVIEW_MAX_LENGTH) + "…";
		}
		createNotification(userRepository.getReferenceById(recipientId), NotificationType.CHAT_MESSAGE, CHAT_MESSAGE_TITLE,
			sender.getName() + ": " + preview, NotificationRefType.CHAT_ROOM, chatRoomId);
	}

	/**
	 * 임대인이 중개를 신청하면 배정된 중개사에게 알림을 만든다 (NOTIFY_022).
	 * 지정 신청과 랜덤 배정 모두 중개사가 할 일(수락)은 같아서 문구를 나누지 않는다.
	 * 신청 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createBrokerageRequestNotification(Long agentUserId, Long brokerageRequestId, String landlordName,
			String roadAddress) {
		createNotification(userRepository.getReferenceById(agentUserId), NotificationType.BROKERAGE_REQUESTED,
			BROKERAGE_REQUESTED_TITLE, landlordName + "님이 " + roadAddress + " 매물 중개를 신청했어요.",
			NotificationRefType.BROKERAGE_REQUEST, brokerageRequestId);
	}

	/**
	 * 관심 매물의 가격이 바뀌거나 삭제·계약되면 그 매물을 담은 사람 모두에게 알림을 만든다 (NOTIFY_020).
	 * 매물 쪽 저장이 끝난 뒤 불리므로 새 트랜잭션에서 한 번에 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createFavoriteChangedNotifications(Long propertyId, String roadAddress, FavoriteChangeType changeType,
			Long excludedUserId) {
		String title = switch (changeType) {
			case PRICE_CHANGED -> "관심 매물 가격 변경";
			case DELETED -> "관심 매물 삭제";
			case CONTRACTED -> "관심 매물 계약 완료";
		};
		String body = roadAddress + switch (changeType) {
			case PRICE_CHANGED -> " 매물의 가격이 바뀌었어요.";
			case DELETED -> " 매물이 삭제됐어요.";
			case CONTRACTED -> " 매물의 계약이 체결됐어요.";
		};
		favoriteRepository.findUserIdsByPropertyId(propertyId).stream()
			.filter(userId -> !userId.equals(excludedUserId))
			.forEach(userId -> createNotification(userRepository.getReferenceById(userId), NotificationType.FAVORITE_CHANGED,
				title, body, NotificationRefType.PROPERTY, propertyId));
	}

	/**
	 * 임차인이 AS를 접수하면 매물 임대인에게 알림을 만든다 (NOTIFY_015).
	 * 접수 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createAfterSalesRequestNotification(Long landlordUserId, Long asRequestId, String tenantName,
			String roadAddress) {
		createNotification(userRepository.getReferenceById(landlordUserId), NotificationType.AS_REQUESTED,
			AS_REQUESTED_TITLE, tenantName + "님이 " + roadAddress + " 매물에 AS를 요청했어요.",
			NotificationRefType.AS_REQUEST, asRequestId);
	}

	/**
	 * 임대인이 AS 요청에 댓글로 답변하면 접수한 임차인에게 알림을 만든다 (NOTIFY_016).
	 * 댓글 내용은 길이와 개인 내용 문제로 넣지 않는다. 댓글 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createAfterSalesCommentNotification(Long tenantUserId, Long asRequestId, String roadAddress) {
		createNotification(userRepository.getReferenceById(tenantUserId), NotificationType.AS_ANSWERED,
			AS_ANSWERED_TITLE, roadAddress + " 매물 AS 요청에 답변이 달렸어요.", NotificationRefType.AS_REQUEST, asRequestId);
	}

	/**
	 * 임대인이 AS 처리 상태를 바꾸면 접수한 임차인에게 알림을 만든다 (NOTIFY_016).
	 * 상태 변경 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createAfterSalesStatusNotification(Long tenantUserId, Long asRequestId, String roadAddress,
			AsStatus asStatus) {
		String statusLabel = switch (asStatus) {
			case RECEIVED -> "접수 완료";
			case CHECKING -> "확인 중";
			case IN_PROGRESS -> "처리 중";
			case COMPLETED -> "처리 완료";
		};
		createNotification(userRepository.getReferenceById(tenantUserId), NotificationType.AS_ANSWERED,
			AS_STATUS_CHANGED_TITLE, roadAddress + " 매물 AS 요청이 '" + statusLabel + "' 상태로 바뀌었어요.",
			NotificationRefType.AS_REQUEST, asRequestId);
	}

	/**
	 * 임차인이 입주 하자 사진을 올리면 계약 임대인에게 알림을 만든다 (NOTIFY_017).
	 * 사진은 계약에 묶여 있어 계약을 가리킨다. 사진 저장이 끝난 뒤 불리므로 새 트랜잭션에서 저장한다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createMoveInDefectPhotoNotification(Long landlordUserId, Long contractId, String tenantName,
			String roadAddress, int photoCount) {
		createNotification(userRepository.getReferenceById(landlordUserId), NotificationType.DEFECT_PHOTO_UPLOADED,
			DEFECT_PHOTO_UPLOADED_TITLE, tenantName + "님이 " + roadAddress + " 매물의 입주 하자 사진 " + photoCount + "장을 올렸어요.",
			NotificationRefType.CONTRACT, contractId);
	}

	/**
	 * 입주 하자 사진 업로드 마감 하루 전에 사진을 올리지 않은 임차인에게 안내 알림을 만든다 (NOTIFY_018).
	 * 같은 계약에 이미 보냈으면 다시 만들지 않는다. 계약마다 따로 저장해 한 건이 실패해도 다른 계약은 이어 간다
	 */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void createMoveInDeadlineNotification(Long tenantUserId, Long contractId, String roadAddress,
			LocalDate deadline) {
		if (notificationRepository.existsByTypeAndRefTypeAndRefId(NotificationType.DEFECT_PHOTO_DEADLINE,
				NotificationRefType.CONTRACT, contractId)) {
			return;
		}
		createNotification(userRepository.getReferenceById(tenantUserId), NotificationType.DEFECT_PHOTO_DEADLINE,
			DEFECT_PHOTO_DEADLINE_TITLE, roadAddress + " 매물의 입주 하자 사진은 " + deadline.getMonthValue() + "월 "
				+ deadline.getDayOfMonth() + "일까지 올릴 수 있어요.",
			NotificationRefType.CONTRACT, contractId);
	}

	/**
	 * 내 알림을 최신순으로 size개 준다. cursor가 있으면 그보다 오래된 것, unreadOnly면 안 읽은 것만 준다 (NOTIFY_007, NOTIFY_021).
	 * 알림 화면은 20개씩, 헤더 종 아이콘 미리보기는 5개를 받는다
	 */
	@Transactional(readOnly = true)
	public NotificationDto.ListResponse readNotifications(Long userId, Long cursor, int size, boolean unreadOnly) {
		if (size < 1 || size > MAX_PAGE_SIZE) {
			throw NotificationException.invalidRequest();
		}
		// 하나 더 받아서 더 오래된 알림이 남았는지 안다
		List<Notification> found = notificationRepository.findPage(userId, cursor, unreadOnly, Limit.of(size + 1));
		boolean hasNext = found.size() > size;
		List<NotificationDto.ItemResponse> notifications = found.subList(0, Math.min(found.size(), size)).stream()
			.map(NotificationDto.ItemResponse::from)
			.toList();
		Long nextCursor = hasNext ? notifications.get(notifications.size() - 1).getNotificationId() : null;
		return new NotificationDto.ListResponse(notifications, nextCursor, hasNext);
	}

	@Transactional(readOnly = true)
	public NotificationDto.UnreadCountResponse readUnreadCount(Long userId) {
		return new NotificationDto.UnreadCountResponse(notificationRepository.countByUser_UserIdAndReadAtIsNull(userId));
	}

	/** 알림을 눌러 읽음으로 바꾼다. 이미 읽었으면 그대로 둔다. 내 알림이 아니면 있는지도 알리지 않는다 (NOTIFY_007, NOTIFY_021) */
	@Transactional
	public void updateRead(Long userId, Long notificationId) {
		Notification notification = notificationRepository.findByNotificationIdAndUser_UserId(notificationId, userId)
			.orElseThrow(NotificationException::notificationNotFound);
		if (notification.getReadAt() == null) {
			notification.read();
			publishUnreadCount(userId);
		}
	}

	/** 안 읽은 내 알림을 모두 읽음으로 바꾼다 (NOTIFY_007, NOTIFY_021) */
	@Transactional
	public void updateReadAll(Long userId) {
		readAll(notificationRepository.findAllByUser_UserIdAndReadAtIsNull(userId), userId);
	}

	/** 채팅방에서 메시지를 읽으면 그 방의 새 메시지 알림도 읽음으로 바꾼다 (CHAT_008) */
	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void updateChatMessageRead(Long userId, Long chatRoomId) {
		readAll(unreadChatNotifications(userId, chatRoomId), userId);
	}

	private void readAll(List<Notification> unreadNotifications, Long userId) {
		if (unreadNotifications.isEmpty()) {
			return;
		}
		unreadNotifications.forEach(Notification::read);
		publishUnreadCount(userId);
	}

	// 숫자는 확정된 뒤 NotificationPublisher가 보낸다. 같은 트랜잭션에서 세어 방금 바뀐 것까지 들어간다
	private void publishUnreadCount(Long userId) {
		notificationRepository.flush();
		eventPublisher.publishEvent(new NotificationUnreadCountChangedEvent(userId,
			notificationRepository.countByUser_UserIdAndReadAtIsNull(userId)));
	}

	private List<Notification> unreadChatNotifications(Long userId, Long chatRoomId) {
		return notificationRepository.findAllByUser_UserIdAndTypeAndRefTypeAndRefIdAndReadAtIsNull(userId,
			NotificationType.CHAT_MESSAGE, NotificationRefType.CHAT_ROOM, chatRoomId);
	}
}
