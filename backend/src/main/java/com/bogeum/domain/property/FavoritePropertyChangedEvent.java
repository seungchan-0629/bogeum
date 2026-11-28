package com.bogeum.domain.property;

import com.bogeum.common.enums.FavoriteChangeType;

/**
 * 관심 매물로 담길 수 있는 매물의 가격이 바뀌었거나 삭제·계약됐다. 저장이 확정되면 담은 사람에게 알림이 간다 (NOTIFY_020).
 * excludedUserId는 알림에서 뺄 사람이다. 계약한 임차인이 자기 계약 알림을 받지 않게 한다. 없으면 null
 */
public record FavoritePropertyChangedEvent(Long propertyId, String roadAddress, FavoriteChangeType changeType,
		Long excludedUserId) {
}
