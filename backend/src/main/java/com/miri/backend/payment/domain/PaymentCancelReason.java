package com.miri.backend.payment.domain;

/** 환불 사유. 결제당 사유별로 한 번만 생긴다(uk_payment_cancel_reason). */
public enum PaymentCancelReason {

	/** 모집 취소에 따른 남은 금액 전액 환불. */
	RECRUITMENT_CANCELLED,

	/** 구매 확정 시 결제 금액과 요청 금액의 차액 환불(D7). */
	PURCHASE_ADJUSTMENT,

	/** 구매 시작 전 참여자 직접 결제 취소(D5). */
	PARTICIPANT_CANCELLED

}
