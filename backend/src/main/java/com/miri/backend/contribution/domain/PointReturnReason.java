package com.miri.backend.contribution.domain;

/** 예약 반환(RETURN) 사유(설계 §3.1, §7). */
public enum PointReturnReason {

	/** 주문 철회. */
	WITHDRAWN,
	/** 모집 취소. 실제 PG 환불 완료 여부와 무관하다. */
	RECRUITMENT_CANCELLED,
	/** 구매 시작 시 결제 미완료로 구매 대상에서 제외. */
	UNPAID_EXCLUDED,
	/** 구매 확정 시 전량 미구매. */
	NOT_PURCHASED,
	/** 구매 확정 시 실제 구매는 있으나 요청 금액 0원이라 정산 몫이 없음. */
	ZERO_AMOUNT,
	/** 최초 예약 후 7일 경과. */
	EXPIRED

}
