package com.miri.backend.receipt.analysis;

import java.util.Objects;

/** {@link ReceiptExtractionValidator}의 결과. 구현은 {@link Valid}와 {@link Invalid}뿐이다. */
public sealed interface ExtractionValidationResult {

	/**
	 * 구조와 의미 검증을 모두 통과한 추출 결과. 판독 범위는 {@code COMPLETE} 또는 {@code PARTIAL}이다.
	 *
	 * <p>{@link ReceiptExtractionV1}과 {@link ExtractedLineV1}은 누구나 만들 수 있는 원본 값 레코드이므로, 검증 완료
	 * 여부는 이 타입이 보장한다. record의 표준 생성자는 record와 같은 접근 범위(public)를 가져야 해서 검증하지 않은
	 * 추출 결과를 감쌀 수 있으므로 final 클래스로 둔다. 생성자는
	 * {@link ReceiptExtractionValidator.ValidationProof}를 요구하고, 그 인스턴스는 검증기만 만들 수 있다. 따라서 같은
	 * 패키지에서도 {@link ReceiptExtractionValidator#validate(byte[])}를 거치지 않고는 만들 수 없다. Task 8-4b의 매칭은
	 * 이 타입을 입력으로 받는다. 담긴 값은 모두 불변이다.
	 */
	final class Valid implements ExtractionValidationResult {

		private final ReceiptExtractionV1 extraction;

		Valid(ReceiptExtractionV1 extraction, ReceiptExtractionValidator.ValidationProof proof) {
			Objects.requireNonNull(proof, "proof");
			Objects.requireNonNull(extraction, "extraction");
			if (extraction.coverage() == ReceiptExtractionV1.Coverage.UNREADABLE || extraction.lines().isEmpty()) {
				throw new IllegalArgumentException("A valid extraction must contain readable lines");
			}
			this.extraction = extraction;
		}

		public ReceiptExtractionV1 extraction() {
			return extraction;
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Valid that && extraction.equals(that.extraction);
		}

		@Override
		public int hashCode() {
			return extraction.hashCode();
		}

		@Override
		public String toString() {
			return "Valid[extraction=" + extraction + "]";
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
