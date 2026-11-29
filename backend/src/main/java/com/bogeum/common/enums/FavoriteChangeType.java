package com.bogeum.common.enums;

/**
 * 관심 매물에 담은 사람에게 알리는 매물 변동 (NOTIFY_020)
 */
public enum FavoriteChangeType {
	PRICE_CHANGED, // 가격(거래 유형·보증금·월세) 변경 (PROPERTY_006)
	DELETED, // 매물 삭제 (PROPERTY_007)
	CONTRACTED // 계약 체결 (PROPERTY_011)
}
