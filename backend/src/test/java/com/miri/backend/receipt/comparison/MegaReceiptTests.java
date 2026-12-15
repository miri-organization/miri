package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.complete;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.item;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.partial;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.MATCH;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.MISMATCH;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.UNKNOWN;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;

class MegaReceiptTests {

	private static final String NAME = "아메리카노";
	private static final String HEADER = "[포장](ICE)아메리카노\n";
	private static final String BASIC = HEADER + "2,000 1 0 2,000";
	private static final String SHOT = BASIC + "\nㄴ▶샷 추가\n600 1 0 600";
	private static final ReceiptLayout V3 = ReceiptLayout.forAnalysis("matcher-v3", "receipt-v4-mega");
	private static final ReceiptLayout V4 = ReceiptLayout.forAnalysis("matcher-v4", "receipt-v4-mega");
	private static final OptionLabel ICE = new OptionLabel(210003, "온도", "ICE");
	private static final OptionLabel EXTRA = new OptionLabel(210151, "샷 추가", "샷 추가");
	private static final OptionLabel SYRUP = new OptionLabel(210153, "시럽 추가", "시럽 추가");
	private static final CatalogGroup TEMP = new CatalogGroup(21002, "온도", 1, 1,
			List.of(new CatalogOption(210002, "HOT", true), new CatalogOption(210003, "ICE", true)));
	private static final CatalogGroup SHOTS = new CatalogGroup(21106, "샷 추가", 0, 1,
			List.of(new CatalogOption(210151, "샷 추가", true), new CatalogOption(210152, "2샷 추가", true)));
	private static final CatalogGroup SYRUPS = new CatalogGroup(21107, "시럽 추가", 0, 2,
			List.of(new CatalogOption(210153, "시럽 추가", true), new CatalogOption(210154, "라이트바닐라시럽 추가", true)));
	private static final CatalogMenu COFFEE = new CatalogMenu(2102, 2, NAME, true, List.of(TEMP, SHOTS, SYRUPS));

	private static OrderedItem order(int count, OptionLabel... labels) {
		var options = List.of(labels);
		return new OrderedItem(options.getLast().optionId(),
				OrderCombination.of(2102L, options.stream().map(OptionLabel::optionId).toList()), NAME, options, count);
	}

	private static ComparisonInput input(ReceiptLayout layout, OrderedItem... orders) {
		return new ComparisonInput(2, List.of(orders), List.of(COFFEE), layout);
	}

	private static Valid receipt(String raw, int count, String... options) {
		return complete(item(raw, NAME, "ICE", null, List.of(options), count));
	}

	private static ComparisonItem.Result result(Valid receipt, OrderedItem order) {
		return ReceiptComparator.compare(receipt, input(V4, order)).items().getFirst().result();
	}

	@Test
	void r18AndR19BasicAndR11ShotMatchOnlyWithTheNewVersionAndRecompareIdentically() {
		for (boolean shot : List.of(false, true)) {
			var valid = shot ? receipt(SHOT, 1, "샷 추가") : receipt(BASIC, 1);
			var ordered = shot ? order(1, ICE, EXTRA) : order(1, ICE);
			for (String version : List.of("matcher-v3", "matcher-v4")) {
				var input = input(ReceiptLayout.forAnalysis(version, "receipt-v4-mega"), ordered);
				var first = ReceiptComparator.compare(valid, input);
				var original = valid.extraction().lines().getFirst();
				assertThat(first.items().getFirst().result()).isEqualTo(version.equals("matcher-v3") ? UNKNOWN : MATCH);
				assertThat(first.lines().getFirst().extracted()).isEqualTo(original);
				var edit = new LineEdit(1, original.kind(), Source.MODEL, original, 1, new LineEdit.Decision.Auto());
				assertThat(ReceiptComparator.recompare(first.coverage(), List.of(edit), input)).isEqualTo(first);
			}
		}
	}

	@Test
	void normalizedExtractionWithoutPricesStillRequiresAnIndependentCountPerLine() {
		assertThat(result(receipt(HEADER + "1", 1), order(1, ICE))).isEqualTo(MATCH);
		assertThat(result(receipt(HEADER + "1\nㄴ▶샷 추가 1", 1, "샷 추가"), order(1, ICE, EXTRA))).isEqualTo(MATCH);
		assertThat(result(receipt(HEADER + "ㄴ▶샷 추가 1", 1, "샷 추가"), order(1, ICE, EXTRA))).isEqualTo(UNKNOWN);
	}

	@Test
	void twoDrinksAndTwoShotsUseTheSecondColumnAndCheckTheDiscount() {
		var two = receipt("[매장](ICE) 아메리카노\n2000 2 500 3500\n↳▶ 샷 추가\n600 2 0 1,200", 2, "샷 추가");
		assertThat(result(two, order(2, ICE, EXTRA))).isEqualTo(MATCH);
		assertThat(result(two, order(1, ICE, EXTRA))).isEqualTo(MISMATCH);
		assertThat(result(receipt(HEADER + "2000 2 0 4000", 1), order(1, ICE))).isEqualTo(UNKNOWN);
	}

	@Test
	void missingShotOnTheProductionReceiptNeverConfirmsAPaidOption() {
		var basic = receipt(BASIC, 1);
		assertThat(result(basic, order(1, ICE, EXTRA))).isEqualTo(UNKNOWN);
		assertThat(result(basic, order(1, ICE, SYRUP))).isEqualTo(UNKNOWN);
		assertThat(result(receipt(BASIC, 1, "샷 추가"), order(1, ICE, EXTRA))).isEqualTo(UNKNOWN);
		assertThat(result(receipt(SHOT, 1), order(1, ICE))).isEqualTo(UNKNOWN);
		assertThat(ReceiptComparator.compare(basic, input(V4, order(1, ICE), order(1, ICE, EXTRA))).items())
			.allMatch(i -> i.result() == UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"2,000 1 0 2,001", "2,00 1 0 200", "2,000 1 0", "2,000 1 0 2000 1",
			"2,000 01 0 2,000", "2000 -1 0 2000", "2000 1.0 0 2000", "2000 1 -50 2050",
			"2000 1 2000 0", "2000 1 0 2000\n취소", "2000 1 0 2000\n600 1 0 600",
			"2000 1 0 2000\nㄴ미등록 1", "2000 1 0 2000\nㄴ▶샷 추가\n600 2 0 1200"})
	void invalidOrAmbiguousRowsNeverProveTheBaseDrink(String rows) {
		assertThat(result(receipt(HEADER + rows, 1), order(1, ICE))).isEqualTo(UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"600 2 0 1200", "600 1 0 601", "0 1 0 0", "600 1 0", "1\nㄴ▶샷 추가 1", "2", ""})
	void missingInconsistentOrDuplicateShotCountsStayUnknown(String count) {
		var valid = receipt(BASIC + "\nㄴ▶샷 추가\n" + count, 1, "샷 추가");
		assertThat(result(valid, order(1, ICE, EXTRA))).isEqualTo(UNKNOWN);
	}

	@Test
	void onlyCompleteReadableKnownPrintsCanExcludeUnprintedChoices() {
		var plain = order(1, ICE);
		assertThat(result(partial(item(BASIC, NAME, "ICE", null, List.of(), 1)), plain)).isEqualTo(UNKNOWN);
		assertThat(result(complete(item(BASIC, NAME, "ICE", null, List.of(), 1, "CROPPED_OR_BLURRED")), plain))
			.isEqualTo(UNKNOWN);
		assertThat(result(receipt("아메리카노 ICE 1", 1), plain)).isEqualTo(UNKNOWN);
		var newGroup = new CatalogGroup(100, "원두", 0, 1, List.of(new CatalogOption(500, "디카페인", true)));
		var menu = new CatalogMenu(2102, 2, NAME, true, List.of(TEMP, SHOTS, SYRUPS, newGroup));
		var changed = new ComparisonInput(2, List.of(plain), List.of(menu), V4);
		assertThat(ReceiptComparator.compare(receipt(BASIC, 1), changed).items().getFirst().result()).isEqualTo(UNKNOWN);
		for (String prompt : List.of("receipt-v4-common", "receipt-v4-paik", "receipt-v4-starbucks")) {
			var layout = ReceiptLayout.forAnalysis("matcher-v4", prompt);
			assertThat(layout).isEqualTo(ReceiptLayout.forAnalysis("matcher-v3", prompt));
			assertThat(ReceiptComparator.compare(receipt(BASIC, 1), input(layout, plain)).items().getFirst().result())
				.isEqualTo(UNKNOWN);
		}
	}

	@Test
	void unambiguousMenuStillNeedsValidQuantityEvidence() {
		var temp = new CatalogGroup(21003, "온도", 1, 1, List.of(new CatalogOption(210004, "ICE", true)));
		var menu = new CatalogMenu(2103, 2, "메가리카노", true, List.of(temp));
		var order = new OrderedItem(1, OrderCombination.of(2103L, List.of(210004L)), menu.name(),
				List.of(new OptionLabel(210004, "온도", "ICE")), 1);
		var valid = complete(item("[포장](ICE)메가리카노\n3,300 1 0 3,300", menu.name(), "ICE", null, List.of(), 1));
		assertThat(ReceiptComparator.compare(valid, new ComparisonInput(2, List.of(order), List.of(menu), V3))
			.items().getFirst().result()).isEqualTo(UNKNOWN);
		assertThat(ReceiptComparator.compare(valid, new ComparisonInput(2, List.of(order), List.of(menu), V4))
			.items().getFirst().result()).isEqualTo(MATCH);
	}
}
