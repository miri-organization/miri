package com.miri.backend.receipt.analysis;

import java.util.List;
import java.util.Objects;

/**
 * JSON Schema V1을 통과한 모델 추출 결과(계약서 §3). 모델이 보고한 값을 바꾸지 않고 그대로 담는다.
 *
 * <p>이 레코드를 만드는 정상 경로는 {@link ReceiptExtractionValidator}다. 검증기가 성공으로 돌려주는 값의
 * {@code coverage}는 {@code COMPLETE} 또는 {@code PARTIAL}이고 {@code lines}는 1~100개다. 직접 생성한 값은 검증되지
 * 않은 값이며, 검증 완료 보장은 {@link ExtractionValidationResult.Valid}로만 받는다. {@code toString()}은 영수증
 * 원문을 출력하지 않는다.
 */
public record ReceiptExtractionV1(int schemaVersion, Coverage coverage, List<ExtractedLineV1> lines) {

	public static final int SCHEMA_VERSION = 1;

	/** 공급자 독립 JSON Schema V1의 클래스패스 위치. Task 8-7 어댑터가 구조화 출력 규격으로 사용한다. */
	public static final String SCHEMA_RESOURCE = "receipt/analysis/receipt-extraction-v1.schema.json";

	public static final int MAX_LINES = 100;

	public ReceiptExtractionV1 {
		Objects.requireNonNull(coverage, "coverage");
		lines = List.copyOf(lines);
	}

	@Override
	public String toString() {
		return "ReceiptExtractionV1[schemaVersion=" + schemaVersion + ", coverage=" + coverage + ", lines="
				+ lines.size() + "]";
	}

	/** 모델이 판단한 판독 범위. {@code COMPLETE}는 정확성 보증이 아니라 판독 범위에 대한 입력이다. */
	public enum Coverage {

		COMPLETE,

		PARTIAL,

		UNREADABLE

	}

}
