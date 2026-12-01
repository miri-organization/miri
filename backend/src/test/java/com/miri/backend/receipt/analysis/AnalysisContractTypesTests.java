package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.receipt.analysis.AnalysisOutcome.Failure;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Success;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;

/** 계약서 §3의 입력·결과 타입과 실패 코드 집합. */
class AnalysisContractTypesTests {

	@Test
	void failureCodesMatchContractAndFitColumn() {
		assertThat(Arrays.stream(AnalysisFailureCode.values()).map(Enum::name)).containsExactly("TIMEOUT",
				"PROVIDER_UNAVAILABLE", "PROVIDER_REFUSED", "INVALID_RESPONSE", "IMAGE_UNREADABLE",
				"IMAGE_UNAVAILABLE", "WORKER_LOST");
		assertThat(AnalysisFailureCode.values()).allSatisfy(code -> assertThat(code.name()).hasSizeLessThanOrEqualTo(40));
	}

	@Test
	void deliveryEvidenceMatchesContract() {
		assertThat(Arrays.stream(DeliveryEvidence.values()).map(Enum::name)).containsExactly("NOT_SENT", "SENT",
				"UNCERTAIN");
	}

	@ParameterizedTest
	@ValueSource(strings = {"image/jpeg", "image/png"})
	void acceptsStoredImageMediaTypes(String mediaType) {
		assertThat(new ReceiptImageInput(new byte[] {1}, mediaType, 1, "p".repeat(32)).mediaType())
			.isEqualTo(mediaType);
	}

	@Test
	void rejectsInvalidInput() {
		byte[] image = {1};
		assertThatIllegalArgumentException().isThrownBy(() -> new ReceiptImageInput(new byte[0], "image/png", 1, "p1"));
		for (String mediaType : List.of("image/gif", "image/webp", "IMAGE/PNG", "image/jpg", "")) {
			assertThatIllegalArgumentException().isThrownBy(() -> new ReceiptImageInput(image, mediaType, 1, "p1"));
		}
		assertThatIllegalArgumentException().isThrownBy(() -> new ReceiptImageInput(image, "image/png", 2, "p1"));
		assertThatIllegalArgumentException().isThrownBy(() -> new ReceiptImageInput(image, "image/png", 0, "p1"));
		assertThatIllegalArgumentException().isThrownBy(() -> new ReceiptImageInput(image, "image/png", 1, " "));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new ReceiptImageInput(image, "image/png", 1, "p".repeat(33)));
		assertThatNullPointerException().isThrownBy(() -> new ReceiptImageInput(null, "image/png", 1, "p1"));
		assertThatNullPointerException().isThrownBy(() -> new ReceiptImageInput(image, null, 1, "p1"));
		assertThatNullPointerException().isThrownBy(() -> new ReceiptImageInput(image, "image/png", 1, null));
	}

	@Test
	void inputCopiesImageAndHidesItInToString() {
		byte[] image = {7, 8, 9};
		ReceiptImageInput input = new ReceiptImageInput(image, "image/jpeg", 1, "p1");

		image[0] = 0;
		input.imageBytes()[1] = 0;

		assertThat(input.imageBytes()).containsExactly(7, 8, 9);
		assertThat(input).isEqualTo(new ReceiptImageInput(new byte[] {7, 8, 9}, "image/jpeg", 1, "p1"));
		assertThat(input.toString()).contains("3 bytes").doesNotContain("[7");
	}

	@Test
	void successCopiesBodyAndHidesItInToString() {
		byte[] body = "{\"secret\":\"카드 1234\"}".getBytes(StandardCharsets.UTF_8);
		Success success = new Success(body, DeliveryEvidence.SENT);

		body[0] = 'x';

		assertThat(success.jsonUtf8()[0]).isEqualTo((byte) '{');
		assertThat(success.toString()).contains(body.length + " bytes").doesNotContain("secret").doesNotContain("카드");
		assertThatNullPointerException().isThrownBy(() -> new Success(null, DeliveryEvidence.SENT));
		assertThatNullPointerException().isThrownBy(() -> new Success(body, null));
	}

	@Test
	void failureRequiresCodeAndEvidence() {
		assertThat(new Failure(AnalysisFailureCode.PROVIDER_REFUSED, DeliveryEvidence.UNCERTAIN).deliveryEvidence())
			.isEqualTo(DeliveryEvidence.UNCERTAIN);
		assertThatNullPointerException().isThrownBy(() -> new Failure(null, DeliveryEvidence.NOT_SENT));
		assertThatNullPointerException().isThrownBy(() -> new Failure(AnalysisFailureCode.TIMEOUT, null));
	}

	@Test
	void extractionToStringOmitsReceiptText() {
		ExtractedLineV1 line = new ExtractedLineV1(Kind.ITEM, "홍길동 010-0000-0000", "카페 라떼", "카페 라떼", null, "L",
				List.of("샷 추가"), 1, List.of());
		ReceiptExtractionV1 extraction = new ReceiptExtractionV1(1, Coverage.COMPLETE, List.of(line));

		assertThat(line.toString()).doesNotContain("홍길동").doesNotContain("카페").doesNotContain("샷");
		assertThat(extraction.toString()).doesNotContain("홍길동").contains("lines=1");
	}

	@Test
	void validResultRequiresReadableLines() {
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new Valid(new ReceiptExtractionV1(1, Coverage.UNREADABLE, List.of())));
		assertThatIllegalArgumentException()
			.isThrownBy(() -> new Valid(new ReceiptExtractionV1(1, Coverage.COMPLETE, List.of())));
	}

}
