package com.miri.backend.payment.dto;

/**
 * 재동기화 결과(A10). 승인은 시작한 지 30초가 지난 승인 처리 중 시도, 환불은 진행 중·결과 미확정 환불이 대상이다. 모집이 취소됐으면
 * 다시 생긴 환불 가능 잔액(참여자 취소 실패 등)도 모집 취소 환불로 요청한다. 화면은 이후 A4 또는 A6를 다시 조회한다.
 *
 * @param paid 결제 완료로 확정된 승인 수
 * @param failed 실패로 확정된 승인 수
 * @param confirming 아직 결과 미확정인 승인 수
 * @param refunded 완료가 확인된 환불 수
 * @param refundFailed 확정 실패한 환불 수
 * @param refundPending 아직 진행 중·결과 미확정인 환불 수
 */
public record PaymentSyncResponse(int paid, int failed, int confirming, int refunded, int refundFailed,
		int refundPending) {

	/** 승인만 집계한 결과(환불 대상 없음). */
	public PaymentSyncResponse(int paid, int failed, int confirming) {
		this(paid, failed, confirming, 0, 0, 0);
	}

}
