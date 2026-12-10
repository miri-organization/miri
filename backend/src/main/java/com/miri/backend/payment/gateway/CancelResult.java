package com.miri.backend.payment.gateway;

/** PG 결제 취소(환불) 결과. 완료 여부는 서비스가 {@link PgPayment#balanceAmount()}와 취소 이력으로 판정한다(D20). */
public sealed interface CancelResult {

	/** PG가 취소 요청을 처리하고 Payment 객체를 돌려줌. 이 요청의 취소가 반영됐는지는 아직 판정하지 않은 상태다. */
	record Canceled(PgPayment payment) implements CancelResult {
	}

	/** 확정 오류(취소 불가 결제 등). 같은 요청을 다시 보내도 취소되지 않는다. */
	record Rejected(String code) implements CancelResult {
	}

	/**
	 * 결과를 알 수 없음. 타임아웃·응답 유실·5xx·{@code IDEMPOTENT_REQUEST_PROCESSING}과, 이미 취소됐거나 금액이 맞지 않는다는
	 * 응답({@code ALREADY_CANCELED_PAYMENT}·{@code NOT_CANCELABLE_AMOUNT})이다. 서비스는 결제 조회로 확인한다(설계서 5.2).
	 */
	record Unknown(String reason) implements CancelResult {
	}

}
