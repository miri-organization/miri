package com.miri.backend.payment.domain;

/**
 * 결제 시도 상태(설계서 5.1). 환불 진행 정도는 상태가 아니라 금액 컬럼으로 표현한다.
 */
public enum PaymentStatus {

	/** 결제 준비. 결제창을 열었거나 포기한 상태이며 어떤 행위도 막지 않는다. */
	READY,

	/** 승인 선점 후 PG 응답을 기다리거나 결과가 미확정인 상태. 주문 잠금과 구매 시작·모집 취소 제한 대상이다. */
	CONFIRMING,

	/** PG 승인 완료. 환불이 있어도 상태는 그대로다. */
	PAID,

	/** 승인되지 않고 끝난 시도. */
	FAILED

}
