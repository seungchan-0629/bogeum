package com.bogeum.domain.aftersales;

/** 임차인이 AS를 접수했다. 저장이 확정되면 매물 임대인에게 알림이 간다 (NOTIFY_015) */
public record AfterSalesRequestCreatedEvent(Long asRequestId, Long landlordUserId, String tenantName,
		String roadAddress) {
}
