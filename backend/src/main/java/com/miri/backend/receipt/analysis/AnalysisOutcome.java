package com.miri.backend.receipt.analysis;

import java.util.Arrays;
import java.util.Objects;

/**
 * {@link ReceiptImageAnalyzer}의 결과(계약서 §3).
 *
 * <p>{@link Success}는 공급자가 응답 본문을 돌려줬다는 뜻일 뿐 검증 통과를 뜻하지 않는다. 본문은
 * {@link ReceiptExtractionValidator}로 검증하고, 검증 실패는 Worker가 같은 내부 실패 상태로 기록한다. 두 결과 모두
 * {@code toString()}에 응답 본문을 출력하지 않는다.
 */
public sealed interface AnalysisOutcome {

	DeliveryEvidence deliveryEvidence();

	/**
	 * @param jsonUtf8 검증 전 모델 응답 본문의 UTF-8 바이트. 생성 시와 조회 시 복사한다
	 * @param deliveryEvidence 전송 증거. Fake 성공은 {@code NOT_SENT}다
	 */
	record Success(byte[] jsonUtf8, DeliveryEvidence deliveryEvidence) implements AnalysisOutcome {

		public Success {
			Objects.requireNonNull(jsonUtf8, "jsonUtf8");
			Objects.requireNonNull(deliveryEvidence, "deliveryEvidence");
			jsonUtf8 = jsonUtf8.clone();
		}

		@Override
		public byte[] jsonUtf8() {
			return jsonUtf8.clone();
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Success that && Arrays.equals(jsonUtf8, that.jsonUtf8)
					&& deliveryEvidence == that.deliveryEvidence;
		}

		@Override
		public int hashCode() {
			return Objects.hash(Arrays.hashCode(jsonUtf8), deliveryEvidence);
		}

		@Override
		public String toString() {
			return "Success[jsonUtf8=" + jsonUtf8.length + " bytes, deliveryEvidence=" + deliveryEvidence + "]";
		}

	}

	/**
	 * @param failureCode 정규화한 내부 실패 코드. 공급자 메시지는 담지 않는다
	 * @param deliveryEvidence 실패 시점까지의 전송 증거
	 */
	record Failure(AnalysisFailureCode failureCode, DeliveryEvidence deliveryEvidence) implements AnalysisOutcome {

		public Failure {
			Objects.requireNonNull(failureCode, "failureCode");
			Objects.requireNonNull(deliveryEvidence, "deliveryEvidence");
		}

	}

}
