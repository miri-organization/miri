package com.miri.backend.payment.gateway;

/** PG 결제 조회 결과. */
public sealed interface LookupResult {

	record Found(PgPayment payment) implements LookupResult {
	}

	/** PG에 그 주문번호의 결제가 없음({@code NOT_FOUND_PAYMENT}). */
	record NotFound() implements LookupResult {
	}

	/** 조회 자체가 실패해 알 수 없음. */
	record Unknown(String reason) implements LookupResult {
	}

}
