package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.assertValid;
import static com.miri.backend.receipt.analysis.ExtractionJson.document;
import static com.miri.backend.receipt.analysis.ExtractionJson.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;

/** 불확실 이슈에 따른 사용 제한과 원본 보존(계약서 §3). */
class ExtractedLineV1Tests {

	@Test
	void exposesEveryValueWhenNoIssue() {
		ExtractedLineV1 line = fullLine();

		assertThat(line.usableNormalizedMenuName()).isEqualTo("카페 라떼");
		assertThat(line.usableTemperature()).isEqualTo(Temperature.ICE);
		assertThat(line.usableSize()).isEqualTo("L");
		assertThat(line.usableOptions()).containsExactly("샷 추가");
		assertThat(line.usableQuantity()).isEqualTo(3);
	}

	@Test
	void nameIssueBlocksOnlyName() {
		ExtractedLineV1 line = fullLine(Issue.NAME_UNCLEAR);

		assertThat(line.usableNormalizedMenuName()).isNull();
		assertThat(line.normalizedMenuName()).isEqualTo("카페 라떼");
		assertThat(line.rawItemName()).isEqualTo("카페 라떼");
		assertThat(line.usableTemperature()).isEqualTo(Temperature.ICE);
		assertThat(line.usableSize()).isEqualTo("L");
		assertThat(line.usableOptions()).containsExactly("샷 추가");
		assertThat(line.usableQuantity()).isEqualTo(3);
	}

	@Test
	void temperatureIssueBlocksOnlyTemperature() {
		ExtractedLineV1 line = fullLine(Issue.TEMPERATURE_UNCLEAR);

		assertThat(line.usableTemperature()).isNull();
		assertThat(line.temperature()).isEqualTo(Temperature.ICE);
		assertThat(line.usableNormalizedMenuName()).isEqualTo("카페 라떼");
		assertThat(line.usableQuantity()).isEqualTo(3);
	}

	@Test
	void sizeIssueBlocksOnlySize() {
		ExtractedLineV1 line = fullLine(Issue.SIZE_UNCLEAR);

		assertThat(line.usableSize()).isNull();
		assertThat(line.size()).isEqualTo("L");
		assertThat(line.usableOptions()).containsExactly("샷 추가");
	}

	@ParameterizedTest
	@EnumSource(value = Issue.class, names = {"OPTIONS_UNCLEAR", "OPTION_ATTACHMENT_UNCLEAR"})
	void optionIssuesBlockOptions(Issue issue) {
		ExtractedLineV1 line = fullLine(issue);

		assertThat(line.usableOptions()).isNull();
		assertThat(line.options()).containsExactly("샷 추가");
		assertThat(line.usableQuantity()).isEqualTo(3);
	}

	@Test
	void quantityIssueBlocksQuantityWithoutDefaultingToOne() {
		ExtractedLineV1 line = fullLine(Issue.QUANTITY_UNCLEAR);

		assertThat(line.usableQuantity()).isNull();
		assertThat(line.quantity()).isEqualTo(3);
		assertThat(line.usableNormalizedMenuName()).isEqualTo("카페 라떼");
	}

	@Test
	void unreadQuantityStaysNull() {
		ExtractedLineV1 line = assertValid(document(line("quantity", null))).lines().get(0);

		assertThat(line.quantity()).isNull();
		assertThat(line.usableQuantity()).isNull();
	}

	@Test
	void croppedIssueDoesNotBlockFieldValues() {
		ExtractedLineV1 line = fullLine(Issue.CROPPED_OR_BLURRED);

		assertThat(line.usableNormalizedMenuName()).isEqualTo("카페 라떼");
		assertThat(line.usableTemperature()).isEqualTo(Temperature.ICE);
		assertThat(line.usableSize()).isEqualTo("L");
		assertThat(line.usableOptions()).containsExactly("샷 추가");
		assertThat(line.usableQuantity()).isEqualTo(3);
	}

	@ParameterizedTest
	@EnumSource(value = Kind.class, names = {"UNASSIGNED_OPTION", "UNREADABLE_REGION"})
	void nonItemLinesHaveNoInitialAssignableQuantity(Kind kind) {
		ExtractedLineV1 line = assertValid(document(line("kind", kind.name(), "quantity", 2))).lines().get(0);

		assertThat(line.quantity()).isEqualTo(2);
		assertThat(line.usableQuantity()).isNull();
	}

	@Test
	void keepsEmptyOptionsDistinctFromUnclearOptions() {
		ExtractedLineV1 none = assertValid(document(line("options", List.of()))).lines().get(0);
		ExtractedLineV1 unclear = assertValid(document(line("options", null))).lines().get(0);

		assertThat(none.usableOptions()).isNotNull().isEmpty();
		assertThat(unclear.usableOptions()).isNull();
	}

	@Test
	void copiesListsDefensively() {
		List<String> options = new java.util.ArrayList<>(List.of("샷 추가"));
		List<Issue> issues = new java.util.ArrayList<>(List.of(Issue.SIZE_UNCLEAR));
		ExtractedLineV1 line = new ExtractedLineV1(Kind.ITEM, "카페 라떼 샷 추가 1", null, null, null, null, options, 1,
				issues);

		options.add("시럽 추가");
		issues.add(Issue.NAME_UNCLEAR);

		assertThat(line.options()).containsExactly("샷 추가");
		assertThat(line.issues()).containsExactly(Issue.SIZE_UNCLEAR);
	}

	private static ExtractedLineV1 fullLine(Issue... issues) {
		return assertValid(document(line("rawText", "ICE 카페 라떼 L 샷 추가 3", "rawItemName", "카페 라떼",
				"normalizedMenuName", "카페 라떼", "size", "L", "options", List.of("샷 추가"), "quantity", 3, "issues",
				java.util.Arrays.stream(issues).map(Enum::name).toList())))
			.lines()
			.get(0);
	}

}
