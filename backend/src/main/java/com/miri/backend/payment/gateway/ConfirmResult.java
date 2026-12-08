package com.miri.backend.payment.gateway;

/**
 * PG 승인 결과. 확정 실패({@link Rejected})와 결과 미확정({@link Unknown})을 구분한다(결제 정책 7장).
 * 결과 미확정은 실패로 단정하지 않고 같은 멱등키 재요청이나 조회로 확정한다.
 */
public sealed interface ConfirmResult {

	/** PG 승인 완료. */
	record Approved(PgPayment payment) implements ConfirmResult {
	}

	/** PG가 확정 오류로 거절(카드 거절, 승인 기한 만료 등). 같은 요청을 다시 보내도 승인되지 않는다. */
	record Rejected(String code) implements ConfirmResult {
	}

	/** 다른 요청으로 이미 처리됨({@code ALREADY_PROCESSED_PAYMENT}). 조회로 실제 상태를 확정한다. */
	record AlreadyProcessed() implements ConfirmResult {
	}

	/** 타임아웃, 응답 유실, 5xx, {@code PROVIDER_ERROR}, 처리 중 멱등 요청 등 결과를 알 수 없음. */
	record Unknown(String reason) implements ConfirmResult {
	}

}
