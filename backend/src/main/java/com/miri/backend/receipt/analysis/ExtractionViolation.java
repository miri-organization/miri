package com.miri.backend.receipt.analysis;

/**
 * 응답 검증이 거절한 이유. 응답 내용을 담지 않으므로 운영 진단에 기록할 수 있다.
 *
 * <p>저장·노출하는 값은 {@link #failureCode()}다. 판독 불가({@link #UNREADABLE})만 {@code IMAGE_UNREADABLE}이고,
 * 나머지는 모두 구조적으로 잘못된 응답인 {@code INVALID_RESPONSE}다.
 */
public enum ExtractionViolation {

	/** 256 KiB 초과 */
	RESPONSE_TOO_LARGE,

	/** UTF-8로 해석할 수 없는 바이트(잘린 시퀀스, 과잉 길이 인코딩, 서로게이트 인코딩 등) */
	MALFORMED_UTF8,

	/** JSON 문법 오류, 빈 본문, BOM */
	MALFORMED_JSON,

	/** 중첩 깊이 16 초과 */
	NESTING_TOO_DEEP,

	/** 같은 객체 안의 중복 키 */
	DUPLICATE_KEY,

	/** 첫 JSON 값 뒤의 추가 문서나 내용 */
	TRAILING_CONTENT,

	/** 필수 필드 누락. 값이 {@code null}인 필드는 누락이 아니다 */
	MISSING_FIELD,

	/** 스키마에 없는 필드 */
	UNKNOWN_FIELD,

	/** JSON 타입 불일치. 문자열 {@code "2"}를 정수로 바꾸는 등의 타입 강제 변환을 하지 않는다 */
	WRONG_TYPE,

	/** 정수 필드의 소수·지수 토큰({@code 2.0}, {@code 1e2}). JSON Schema의 {@code integer}만으로는 거절되지 않는다 */
	NON_INTEGER_NUMBER,

	/** 허용되지 않은 enum·상수 값({@code schemaVersion} 포함) */
	UNSUPPORTED_VALUE,

	/** 정수 범위 초과 */
	VALUE_OUT_OF_RANGE,

	/** 문자열 길이(코드 포인트 기준) 범위 초과 */
	STRING_LENGTH_OUT_OF_RANGE,

	/** 배열 최대 크기 초과 */
	TOO_MANY_ITEMS,

	/** 공백·제어·서식 문자만으로 이루어진 문자열 */
	BLANK_STRING,

	/** 짝이 없는 서로게이트 이스케이프처럼 유니코드 문자로 해석할 수 없는 문자열 */
	INVALID_UNICODE,

	/** {@code issues}의 중복 값 */
	DUPLICATE_ISSUE,

	/** {@code UNREADABLE}에 줄이 있거나, {@code COMPLETE}·{@code PARTIAL}에 줄이 없음 */
	COVERAGE_LINES_MISMATCH,

	/** 근거 원문({@code rawText}) 없이 판독값을 보고함 */
	MISSING_EVIDENCE,

	/** 구조는 유효하지만 판독 불가로 보고된 응답 */
	UNREADABLE(AnalysisFailureCode.IMAGE_UNREADABLE);

	private final AnalysisFailureCode failureCode;

	ExtractionViolation() {
		this(AnalysisFailureCode.INVALID_RESPONSE);
	}

	ExtractionViolation(AnalysisFailureCode failureCode) {
		this.failureCode = failureCode;
	}

	public AnalysisFailureCode failureCode() {
		return failureCode;
	}

}
