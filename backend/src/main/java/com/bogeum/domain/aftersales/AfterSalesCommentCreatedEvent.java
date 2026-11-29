package com.bogeum.domain.aftersales;

/** 임대인이 AS 요청에 댓글로 답변했다. 저장이 확정되면 접수한 임차인에게 알림이 간다 (NOTIFY_016) */
public record AfterSalesCommentCreatedEvent(Long asRequestId, Long tenantUserId, String roadAddress) {
}
