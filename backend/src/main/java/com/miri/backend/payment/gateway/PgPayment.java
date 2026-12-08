package com.miri.backend.payment.gateway;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

/**
 * PG가 돌려준 Payment 객체 중 MIRI가 쓰는 필드. 카드 정보와 토스 {@code secret}은 담지 않는다(설계서 6.2 E8).
 *
 * @param status PG 상태(DONE, IN_PROGRESS, ABORTED, EXPIRED, CANCELED, PARTIAL_CANCELED 등)
 */
public record PgPayment(
		String paymentKey,
		String orderId,
		String status,
		int totalAmount,
		int balanceAmount,
		@Nullable String method,
		@Nullable Instant approvedAt,
		boolean partialCancelable) {

	public static final String DONE = "DONE";

	public static final String IN_PROGRESS = "IN_PROGRESS";

	public boolean isDone() {
		return DONE.equals(status);
	}

}
