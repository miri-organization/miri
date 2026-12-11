package com.miri.backend.receipt.analysis;

/**
 * 외부 공급자에게 이미지가 전송되었는지에 대한 증거(계약서 §3, §5 호출 회계).
 *
 * <p>{@code SENT}는 전송 증거일 뿐 과금 성공을 뜻하지 않는다. 전송 여부를 확정할 수 없으면 {@code UNCERTAIN}이다.
 * Fake 분석기는 항상 {@code NOT_SENT}다. 값은 {@code receipt_analysis.dispatch_state}의 종료 값과 같다.
 */
public enum DeliveryEvidence {

	NOT_SENT,

	SENT,

	UNCERTAIN

}
