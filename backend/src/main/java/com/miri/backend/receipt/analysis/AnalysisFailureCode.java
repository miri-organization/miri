package com.miri.backend.receipt.analysis;

/**
 * 분석 시도의 내부 실패 코드(계약서 §3). {@code receipt_analysis.failure_code VARCHAR(40)}에 그대로 저장하고 API
 * DTO의 {@code failureCode}로만 노출한다. 공급자 메시지나 응답 원문은 담지 않는다.
 *
 * <ul>
 * <li>{@code TIMEOUT}: 공급자 응답 제한 시간 초과</li>
 * <li>{@code PROVIDER_UNAVAILABLE}: 공급자 연결 실패, 5xx, 호출 제한 등 일시적 장애</li>
 * <li>{@code PROVIDER_REFUSED}: 공급자가 요청이나 이미지를 거부</li>
 * <li>{@code INVALID_RESPONSE}: 응답이 JSON 구조 또는 의미 검증을 통과하지 못함</li>
 * <li>{@code IMAGE_UNREADABLE}: 응답은 유효하지만 판독 불가({@code coverage=UNREADABLE})</li>
 * <li>{@code IMAGE_UNAVAILABLE}: 분석 직전 저장 이미지를 읽을 수 없음</li>
 * <li>{@code WORKER_LOST}: 대기 만료 또는 실행 소유권 만료</li>
 * </ul>
 */
public enum AnalysisFailureCode {

	TIMEOUT,

	PROVIDER_UNAVAILABLE,

	PROVIDER_REFUSED,

	INVALID_RESPONSE,

	IMAGE_UNREADABLE,

	IMAGE_UNAVAILABLE,

	WORKER_LOST

}
