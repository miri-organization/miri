package com.miri.backend.receipt.analysis;

import java.util.Objects;

import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.ReceiptExtractionParser.Rejection;

/**
 * 모델 응답 본문의 구조·의미 검증 진입점(계약서 §3).
 *
 * <p>구조 검증({@link ReceiptExtractionParser})을 먼저 통과해야 의미 검증을 한다. 따라서 미지 필드가 있는
 * {@code UNREADABLE} 응답처럼 구조가 잘못된 응답은 판독 불가가 아니라 {@code INVALID_RESPONSE}다.
 *
 * <p>의미 검증은 다음 두 가지다. 메뉴·옵션의 실제 유효성, 주문과의 비교는 Task 8-4b가 맡으며 여기서는 주문
 * 정보로 추출값을 고치거나 추론하지 않는다.
 * <ul>
 * <li>{@code coverage=UNREADABLE}(구조 검증에서 빈 목록이 보장됨)은 {@code IMAGE_UNREADABLE}로 끝낸다.</li>
 * <li>판독값에는 근거 원문이 있어야 한다. {@code rawText}가 null인 줄은 품목명, 정규화 이름, 온도, 사이즈, 옵션
 * ({@code []} 포함), 수량을 보고할 수 없다. 빈 옵션 배열도 "관찰된 추가 옵션이 없음"이라는 판독 결과이기 때문이다.</li>
 * </ul>
 *
 * <p>같은 필드의 불확실 이슈가 붙은 값은 거절하지 않고 원본을 보존한다. 사용 제한은
 * {@link ExtractedLineV1}의 {@code usable*} 메서드가 담당한다. 상태가 없으므로 여러 스레드에서 동시에 호출할 수 있다.
 */
public final class ReceiptExtractionValidator {

	private static final ValidationProof PROOF = new ValidationProof();

	private ReceiptExtractionValidator() {
	}

	public static ExtractionValidationResult validate(byte[] jsonUtf8) {
		Objects.requireNonNull(jsonUtf8, "jsonUtf8");
		try {
			ReceiptExtractionV1 extraction = ReceiptExtractionParser.parse(jsonUtf8);
			checkSemantics(extraction);
			return new Valid(extraction, PROOF);
		}
		catch (Rejection rejection) {
			return new Invalid(rejection.violation());
		}
	}

	private static void checkSemantics(ReceiptExtractionV1 extraction) {
		if (extraction.coverage() == ReceiptExtractionV1.Coverage.UNREADABLE) {
			throw new Rejection(ExtractionViolation.UNREADABLE);
		}
		for (ExtractedLineV1 line : extraction.lines()) {
			if (line.rawText() == null && reportsReading(line)) {
				throw new Rejection(ExtractionViolation.MISSING_EVIDENCE);
			}
		}
	}

	private static boolean reportsReading(ExtractedLineV1 line) {
		return line.rawItemName() != null || line.normalizedMenuName() != null || line.temperature() != null
				|| line.size() != null || line.options() != null || line.quantity() != null;
	}

	/**
	 * {@link Valid} 생성 권한. 생성자가 private이므로 이 클래스(검증기) 밖에서는 인스턴스를 만들 수 없고, 유일한 인스턴스는
	 * 공개하지 않는다. 검증 규칙을 다른 클래스에 다시 구현하지 않고 생성 경로만 검증기로 제한한다.
	 */
	static final class ValidationProof {

		private ValidationProof() {
		}

	}

}
