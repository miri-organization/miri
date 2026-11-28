package com.miri.backend.purchase.domain;

/**
 * 아직 충족하지 않은 구매 확정 조건. 선언 순서가 확정 시 검사 순서다(구매 정책 8장, G11).
 * 1차 MVP는 수동 확인만 있으므로 AI 검토 조건은 없다.
 */
public enum ConfirmBlocker {

	ACTUAL_QUANTITY_UNCONFIRMED,
	SHORTAGE_REASON_MISSING,
	NOTHING_PURCHASED,
	REQUESTED_AMOUNT_MISSING,
	AMOUNT_RECHECK_REQUIRED

}
