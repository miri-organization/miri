package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.miri.backend.receipt.analysis.AnalysisOutcome.Failure;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Success;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.FakeReceiptImageAnalyzer.Scenario;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;

class FakeReceiptImageAnalyzerTests {

	private static final ReceiptImageInput INPUT = new ReceiptImageInput(new byte[] {1, 2, 3}, "image/png", 1, "p1");

	@ParameterizedTest
	@EnumSource(Scenario.class)
	void everyScenarioIsNotSentAndValidatesAsExpected(Scenario scenario) {
		AnalysisOutcome outcome = new FakeReceiptImageAnalyzer(scenario).analyze(INPUT);

		assertThat(outcome.deliveryEvidence()).isEqualTo(DeliveryEvidence.NOT_SENT);
		switch (scenario) {
			case NORMAL, SAME_COMBINATION_LINES, HOT_ICE_SPLIT, REQUIRED_OPTION_MISSING, UNREGISTERED_OPTION,
					QUANTITY_NULL, PARTIAL ->
				assertThat(validate(outcome)).isInstanceOf(Valid.class);
			case QUANTITY_STRING -> assertInvalid(outcome, ExtractionViolation.WRONG_TYPE);
			case QUANTITY_DECIMAL -> assertInvalid(outcome, ExtractionViolation.NON_INTEGER_NUMBER);
			case UNREADABLE -> assertInvalid(outcome, ExtractionViolation.UNREADABLE);
			case DUPLICATE_KEY -> assertInvalid(outcome, ExtractionViolation.DUPLICATE_KEY);
			case UNKNOWN_FIELD -> assertInvalid(outcome, ExtractionViolation.UNKNOWN_FIELD);
			case TIMEOUT -> assertThat(outcome).isEqualTo(new Failure(AnalysisFailureCode.TIMEOUT,
					DeliveryEvidence.NOT_SENT));
			default -> throw new AssertionError("Classify the new fake scenario: " + scenario);
		}
	}

	@Test
	void normalReturnsContractExample() {
		ExtractedLineV1 line = extraction(Scenario.NORMAL).lines().get(0);

		assertThat(line.rawText()).isEqualTo("ICE 카페 아메리카노 2");
		assertThat(line.temperature()).isEqualTo(Temperature.ICE);
		assertThat(line.usableQuantity()).isEqualTo(2);
	}

	@Test
	void sameCombinationLinesKeepSeparateLines() {
		List<ExtractedLineV1> lines = extraction(Scenario.SAME_COMBINATION_LINES).lines();

		assertThat(lines).hasSize(2);
		assertThat(lines).extracting(ExtractedLineV1::normalizedMenuName).containsOnly("카페 아메리카노");
		assertThat(lines).extracting(ExtractedLineV1::temperature).containsOnly(Temperature.ICE);
		assertThat(lines).extracting(ExtractedLineV1::options).containsOnly(List.of());
		assertThat(lines).extracting(ExtractedLineV1::quantity).containsExactly(1, 2);
	}

	@Test
	void hotAndIceAreSeparateLines() {
		List<ExtractedLineV1> lines = extraction(Scenario.HOT_ICE_SPLIT).lines();

		assertThat(lines).extracting(ExtractedLineV1::normalizedMenuName).containsOnly("카페 라떼");
		assertThat(lines).extracting(ExtractedLineV1::temperature).containsExactly(Temperature.HOT, Temperature.ICE);
	}

	@Test
	void optionScenariosOnlyCarryReadOptionTexts() {
		assertThat(extraction(Scenario.REQUIRED_OPTION_MISSING).lines().get(0).options()).isEmpty();
		assertThat(extraction(Scenario.UNREGISTERED_OPTION).lines().get(0).usableOptions())
			.containsExactly("코코넛밀크 변경");
	}

	@Test
	void quantityNullIsNotDefaulted() {
		ExtractedLineV1 line = extraction(Scenario.QUANTITY_NULL).lines().get(0);

		assertThat(line.quantity()).isNull();
		assertThat(line.usableQuantity()).isNull();
		assertThat(line.issues()).containsExactly(Issue.QUANTITY_UNCLEAR);
	}

	@Test
	void partialKeepsUnreadableRegion() {
		ReceiptExtractionV1 extraction = extraction(Scenario.PARTIAL);

		assertThat(extraction.coverage()).isEqualTo(Coverage.PARTIAL);
		assertThat(extraction.lines()).extracting(ExtractedLineV1::kind)
			.containsExactly(Kind.ITEM, Kind.UNREADABLE_REGION);
		assertThat(extraction.lines().get(1).usableQuantity()).isNull();
	}

	@Test
	void ignoresInputImageAndReturnsSameFixture() {
		FakeReceiptImageAnalyzer analyzer = new FakeReceiptImageAnalyzer(Scenario.NORMAL);
		ReceiptImageInput other = new ReceiptImageInput(new byte[] {9}, "image/jpeg", 1, "p2");

		assertThat(analyzer.analyze(other)).isEqualTo(analyzer.analyze(INPUT));
	}

	@Test
	void returnsIndependentBodies() {
		Success first = (Success) new FakeReceiptImageAnalyzer(Scenario.NORMAL).analyze(INPUT);
		byte[] body = first.jsonUtf8();
		body[0] = 'x';

		assertThat(first.jsonUtf8()[0]).isEqualTo((byte) '{');
		assertThat(new FakeReceiptImageAnalyzer(Scenario.NORMAL).analyze(INPUT)).isEqualTo(first);
	}

	@Test
	void requiresScenarioAndInput() {
		assertThatNullPointerException().isThrownBy(() -> new FakeReceiptImageAnalyzer(null));
		assertThatNullPointerException().isThrownBy(() -> new FakeReceiptImageAnalyzer(Scenario.NORMAL).analyze(null));
	}

	private static ReceiptExtractionV1 extraction(Scenario scenario) {
		return ((Valid) validate(new FakeReceiptImageAnalyzer(scenario).analyze(INPUT))).extraction();
	}

	private static ExtractionValidationResult validate(AnalysisOutcome outcome) {
		assertThat(outcome).isInstanceOf(Success.class);
		return ReceiptExtractionValidator.validate(((Success) outcome).jsonUtf8());
	}

	private static void assertInvalid(AnalysisOutcome outcome, ExtractionViolation violation) {
		assertThat(validate(outcome)).isEqualTo(new Invalid(violation));
	}

}
