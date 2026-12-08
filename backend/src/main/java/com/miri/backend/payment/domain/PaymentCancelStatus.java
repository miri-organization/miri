package com.miri.backend.payment.domain;

/** 환불 거래 상태(설계서 5.2). */
public enum PaymentCancelStatus {

	/** 예약됨. PG 호출 전이거나 결과가 미확정이다. */
	PENDING,

	/** PG 응답 또는 조회의 balanceAmount·cancels[]로 완료가 확인됨(D20). */
	DONE,

	/** 확정 오류이거나 부분 취소가 불가능해 PG를 호출하지 않음. 정산을 보류한다. */
	FAILED

}
