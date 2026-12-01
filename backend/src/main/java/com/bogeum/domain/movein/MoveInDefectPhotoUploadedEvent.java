package com.bogeum.domain.movein;

/** 임차인이 입주 하자 사진을 올렸다. 저장이 확정되면 계약 임대인에게 알림이 간다 (NOTIFY_017) */
public record MoveInDefectPhotoUploadedEvent(Long contractId, Long landlordUserId, String tenantName,
		String roadAddress, int photoCount) {
}
