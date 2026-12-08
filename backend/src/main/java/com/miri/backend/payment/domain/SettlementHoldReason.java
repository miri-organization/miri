package com.miri.backend.payment.domain;

/** 정산 보류 사유. */
public enum SettlementHoldReason {

	/** 참여자의 미수령 신고. 참여자가 나중에 수령 확인하면 풀린다. */
	NON_RECEIPT,

	/** 이 결제의 환불이 실패함. 운영자 기능이 없어 해제 경로가 없다. */
	REFUND_INCOMPLETE

}
