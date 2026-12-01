package com.miri.backend.receipt.analysis;

import java.util.Objects;

/** {@link ReceiptExtractionValidator}의 결과. */
public sealed interface ExtractionValidationResult {

	/** 구조와 의미 검증을 모두 통과한 추출 결과. 판독 범위는 {@code COMPLETE} 또는 {@code PARTIAL}이다. */
	record Valid(ReceiptExtractionV1 extraction) implements ExtractionValidationResult {

		public Valid {
			Objects.requireNonNull(extraction, "extraction");
			if (extraction.coverage() == ReceiptExtractionV1.Coverage.UNREADABLE || extraction.lines().isEmpty()) {
				throw new IllegalArgumentException("A valid extraction must contain readable lines");
			}
		}

	}

	/** 검증 실패. Worker는 {@link #failureCode()}를 분석 시도의 실패 코드로 기록한다. */
	record Invalid(ExtractionViolation violation) implements ExtractionValidationResult {

		public Invalid {
			Objects.requireNonNull(violation, "violation");
		}

		public AnalysisFailureCode failureCode() {
			return violation.failureCode();
		}

	}

}
