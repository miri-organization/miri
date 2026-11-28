package com.miri.backend.purchase.domain;

import com.miri.backend.global.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 아직 충족하지 않은 구매 확정 조건. 선언 순서가 확정 시 검사 순서다(구매 정책 8장, G11).
 * 1차 MVP는 수동 확인만 있으므로 AI 검토 조건은 없다. 확정 실패 시 같은 이름의 오류 코드로 응답한다.
 */
@Getter
@RequiredArgsConstructor
public enum ConfirmBlocker {

	ACTUAL_QUANTITY_UNCONFIRMED(ErrorCode.ACTUAL_QUANTITY_UNCONFIRMED),
	SHORTAGE_REASON_MISSING(ErrorCode.SHORTAGE_REASON_MISSING),
	NOTHING_PURCHASED(ErrorCode.NOTHING_PURCHASED),
	REQUESTED_AMOUNT_MISSING(ErrorCode.REQUESTED_AMOUNT_MISSING),
	AMOUNT_RECHECK_REQUIRED(ErrorCode.AMOUNT_RECHECK_REQUIRED);

	private final ErrorCode errorCode;

}
