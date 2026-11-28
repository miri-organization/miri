package com.miri.backend.participation.domain;

/**
 * 품목의 구매 결과. 저장하지 않고 주문 수량과 실제 구매 수량에서 계산한다(BP-10, 권한표 12장).
 */
public enum PurchaseResult {

	/** 실제 수량 미입력(NULL). 0으로 기록한 미구매와 구분한다(PUR-18). */
	UNCONFIRMED,
	/** 실제 수량 = 주문 수량. */
	PURCHASED,
	/** 1 ≤ 실제 수량 < 주문 수량. 확정 시 사유 필수. */
	PARTIAL,
	/** 실제 수량 0. 확정 시 사유 필수. */
	NOT_PURCHASED;

	/** 일부 구매와 미구매. 정상 구매 일괄 반영이 덮어쓸 때 확인이 필요한 결과다(BP-11). */
	public boolean isException() {
		return this == PARTIAL || this == NOT_PURCHASED;
	}

}
