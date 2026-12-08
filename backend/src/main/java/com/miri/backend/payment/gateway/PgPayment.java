package com.miri.backend.payment.gateway;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * PG가 돌려준 Payment 객체 중 MIRI가 쓰는 필드. 카드 정보와 토스 {@code secret}은 담지 않는다(설계서 6.2 E8).
 *
 * @param status PG 상태(DONE, IN_PROGRESS, ABORTED, EXPIRED, CANCELED, PARTIAL_CANCELED 등). 환불 완료 판정에는 쓰지 않는다
 * @param balanceAmount 취소하고 남은 금액. 환불 완료는 이 값과 {@code cancels}로 판정한다(D20, PoC P9)
 * @param cancels PG의 취소 이력(오래된 순)
 */
public record PgPayment(
		String paymentKey,
		String orderId,
		String status,
		int totalAmount,
		int balanceAmount,
		@Nullable String method,
		@Nullable Instant approvedAt,
		boolean partialCancelable,
		List<PgCancel> cancels) {

	public static final String DONE = "DONE";

	public static final String IN_PROGRESS = "IN_PROGRESS";

	public PgPayment {
		cancels = List.copyOf(cancels);
	}

	public boolean isDone() {
		return DONE.equals(status);
	}

	/** 완료(DONE)된 취소 금액 합계. */
	public int doneCancelAmount() {
		return cancels.stream().filter(PgCancel::isDone).mapToInt(PgCancel::cancelAmount).sum();
	}

	/**
	 * PG 취소 이력의 한 건.
	 *
	 * @param cancelStatus 토스 {@code cancelStatus}(DONE 등)
	 */
	public record PgCancel(String transactionKey, int cancelAmount, String cancelStatus, @Nullable Instant canceledAt) {

		public boolean isDone() {
			return DONE.equals(cancelStatus);
		}

	}

}
