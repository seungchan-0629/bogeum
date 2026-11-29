package com.bogeum.domain.aftersales;

import com.bogeum.common.enums.AsStatus;

/** 임대인이 AS 처리 상태를 바꿨다. 저장이 확정되면 접수한 임차인에게 알림이 간다 (NOTIFY_016) */
public record AfterSalesStatusChangedEvent(Long asRequestId, Long tenantUserId, String roadAddress,
		AsStatus asStatus) {
}
