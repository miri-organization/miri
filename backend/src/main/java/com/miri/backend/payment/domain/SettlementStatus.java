package com.miri.backend.payment.domain;

/** 모의 정산 몫 상태(설계서 5.3). 실제 지급은 하지 않는다. */
public enum SettlementStatus {

	/** 수령 확인 또는 환불 완료를 기다림. 수령 확인이 없으면 계속 대기한다(D8). */
	WAITING,

	/** 미수령 신고 또는 환불 실패로 보류(D9). */
	ON_HOLD,

	/** 수령 확인과 환불 완료가 모두 확인된 모의 정산 완료. */
	RELEASED

}
