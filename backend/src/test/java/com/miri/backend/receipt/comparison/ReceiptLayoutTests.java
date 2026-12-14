package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.complete;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.item;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.partial;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.MATCH;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.MISMATCH;
import static com.miri.backend.receipt.comparison.ComparisonItem.Result.UNKNOWN;
import static com.miri.backend.receipt.comparison.ReceiptLayout.PAIK;
import static com.miri.backend.receipt.comparison.ReceiptLayout.STARBUCKS;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;

class ReceiptLayoutTests {

	private static final String NAME = "아메리카노";
	private static final String R15 = "아메리카노(ICED) 1\nㄴ각얼음 1";
	private static final OptionLabel ICE = new OptionLabel(1, "온도", "ICE");
	private static final OptionLabel SHOT = new OptionLabel(3, "샷 추가", "샷 추가");
	private static final OptionLabel SYRUP = new OptionLabel(4, "시럽 추가", "시럽 추가");
	private static final CatalogGroup TEMP = new CatalogGroup(10, "온도", 1, 1,
			List.of(new CatalogOption(1, "ICE", true), new CatalogOption(2, "HOT", true)));
	private static final CatalogGroup SHOTS = new CatalogGroup(11, "샷 추가", 0, 1,
			List.of(new CatalogOption(3, "샷 추가", true), new CatalogOption(5, "2샷 추가", true)));
	private static final CatalogGroup SYRUPS = new CatalogGroup(12, "시럽 추가", 0, 1,
			List.of(new CatalogOption(4, "시럽 추가", true)));
	private static final CatalogMenu COFFEE = menu(TEMP, SHOTS, SYRUPS);

	private static CatalogMenu menu(CatalogGroup... groups) {
		return new CatalogMenu(1102, 1, NAME, true, List.of(groups));
	}

	private static OrderedItem order(int count, OptionLabel... labels) {
		List<OptionLabel> options = List.of(labels);
		return new OrderedItem(options.getLast().optionId(), OrderCombination.of(1102L, options.stream().map(OptionLabel::optionId).toList()),
				NAME, options, count);
	}

	private static ComparisonInput input(CatalogMenu menu, OrderedItem... orders) {
		return new ComparisonInput(1, List.of(orders), List.of(menu));
	}

	private static ComparisonInput withLayout(ComparisonInput input, ReceiptLayout layout) {
		return new ComparisonInput(input.cafeId(), input.orderedItems(), input.catalog(), layout);
	}

	private static ReceiptComparison compare(Valid valid, ComparisonInput input, ReceiptLayout layout) {
		return ReceiptComparator.compare(valid, withLayout(input, layout));
	}

	private static Map<String, Object> r15(String... issues) {
		return item(R15, NAME, "ICE", null, List.of("각얼음"), 1, issues);
	}

	@Test
	void optionWithoutSeparateItemEvidenceCannotSupplyQuantity() {
		var row = item("아메리카노(ICED)\n+샷 추가 1", NAME, "ICE", null, List.of("샷 추가"), 1);
		var result = compare(complete(row), input(menu(TEMP, SHOTS), order(1, ICE, SHOT)), PAIK);
		assertThat(result.items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노 ICED 1", "아메리카노(iced) 1", "아메리카노(ICE) 1"})
	void normalizesTemperatureWithAndWithoutParentheses(String raw) {
		var row = item(raw, NAME, "ICE", null, List.of(), 1);
		assertThat(compare(complete(row), input(menu(TEMP), order(1, ICE)), PAIK)
			.items().getFirst().result()).isEqualTo(MATCH);
	}

	@Test
	void optionalGroupsInOtherMenusStayUnresolved() {
		var other = new CatalogMenu(1102, 1, "카페라떼", true, List.of(TEMP, SHOTS));
		var latte = new OrderedItem(1, OrderCombination.of(1102L, List.of(1L)), "카페라떼", List.of(ICE), 1);
		var row = item("카페라떼(ICED) 1\nㄴ각얼음 1", "카페라떼", "ICE", null, List.of("각얼음"), 1);
		assertThat(compare(complete(row), input(other, latte), PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void serviceModeAndOptionPrefixesNeverCreateAnItemCount() {
		for (int quantity : List.of(1, 2)) {
			var row = item("[포장](ICE) 아메리카노\n수량: " + quantity + "\nㄴ▶ 샷 추가 수량: " + quantity,
					NAME, "ICE", null, List.of("ㄴ▶샷 추가"), quantity);
			row.put("rawItemName", "[포장](ICE) 아메리카노");
			var input = input(menu(TEMP, SHOTS), order(quantity, ICE, SHOT));
			assertThat(compare(complete(row), input, ReceiptLayout.COMMON).items().getFirst().result()).isEqualTo(MATCH);
		}
	}

	@Test
	void versionAndBrandStayPinnedForModelRecomparison() {
		var input = input(COFFEE, order(1, ICE));
		var valid = complete(r15());
		var line = valid.extraction().lines().getFirst();
		var edit = new LineEdit(1, line.kind(), Source.MODEL, line, 1, new LineEdit.Decision.Auto());
		var selected = ReceiptLayout.forAnalysis("matcher-v3", "receipt-v4-paik");
		var first = compare(valid, input, selected);
		assertThat(first.items().getFirst().result()).isEqualTo(MATCH);
		assertThat(first.lines().getFirst().extracted()).isEqualTo(line);
		assertThat(ReceiptComparator.recompare(first.coverage(), List.of(edit), withLayout(input, selected))).isEqualTo(first);
		for (var other : List.of(STARBUCKS, ReceiptLayout.COMMON, ReceiptLayout.forAnalysis("matcher-v1", "receipt-v4-paik"))) {
			assertThat(compare(valid, input, other).items().getFirst().result()).isEqualTo(UNKNOWN);
		}
	}

	@Test
	void omissionRequiresCompleteReadAndUnambiguousOrderedCombination() {
		var basic = input(COFFEE, order(1, ICE));
		assertThat(compare(partial(r15()), basic, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
		for (var orders : List.of(input(COFFEE, order(1, ICE, SHOT)), input(COFFEE, order(1, ICE), order(1, ICE, SHOT)))) {
			assertThat(compare(complete(r15()), orders, PAIK).items())
				.allMatch(i -> i.result() == UNKNOWN);
		}
		var noMarker = item("아메리카노(ICED) 1", NAME, "ICE", null, List.of(), 1);
		assertThat(compare(complete(noMarker), basic, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"OPTIONS_UNCLEAR", "OPTION_ATTACHMENT_UNCLEAR", "NAME_UNCLEAR", "CROPPED_OR_BLURRED",
			"TEMPERATURE_UNCLEAR", "QUANTITY_UNCLEAR", "SIZE_UNCLEAR"})
	void uncertainReadingDoesNotConfirmOmittedOptions(String issue) {
		var result = compare(complete(r15(issue)), input(COFFEE, order(1, ICE)), PAIK);
		assertThat(result.items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"\nㄴ미등록 시럽 1 500원", "\nㄴ유료변경 1", "\nㄴ샷 추가 1", "\nㄴ각얼음 1", "\n취소", "\nㄴ2샷 추가 1",
			"\nㄴX-토핑", "\nㄴ수량 1", "\n아메리카노 1"})
	void unknownAndUnreportedEvidenceCannotDisappear(String suffix) {
		var row = r15();
		row.put("rawText", R15 + suffix);
		assertThat(compare(complete(row), input(COFFEE, order(1, ICE)), PAIK)
			.items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void actualCatalogOptionAndRequiredChoiceMustNotBeDiscarded() {
		for (var group : List.of(new CatalogGroup(13, "얼음", 0, 1, List.of(new CatalogOption(6, "각얼음", true))),
				new CatalogGroup(13, "원두", 1, 1, List.of(new CatalogOption(6, "라이트", true),
						new CatalogOption(7, "다크", true))))) {
			var input = input(menu(TEMP, SHOTS, group), order(1, ICE));
			assertThat(compare(complete(r15()), input, PAIK).items().getFirst().result()).isNotEqualTo(MATCH);
		}
	}

	@Test
	void markedReusableCupIsBrandSpecificAndNotAGeneralFreeOptionRule() {
		var input = input(menu(TEMP), order(1, ICE));
		var row = item("아메리카노 ICE 1\n└ 리유저블컵(레드) 1", NAME, "ICE", null, List.of("리유저블컵(레드)"), 1);
		assertThat(compare(complete(row), input, STARBUCKS).items().getFirst().result()).isEqualTo(MATCH);
		assertThat(compare(complete(row), input, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
		var other = item("아메리카노 ICE 1\n└ X-탄산 1", NAME, "ICE", null, List.of("X-탄산"), 1);
		assertThat(compare(complete(other), input, STARBUCKS).items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void separatePaidItemsAreValidatedBeforeAggregation() {
		var row = item("아메리카노(ICE) 1\nㄴ샷 추가 1\n└시럽 추가 1", NAME, "ICE", null, List.of("샷 추가", "시럽 추가"), 1);
		var orders = input(COFFEE, order(2, ICE, SHOT, SYRUP));
		var two = compare(complete(row, row), orders, PAIK);
		assertThat(two.items().getFirst().receiptQuantity()).isEqualTo(2L);
		assertThat(two.items().getFirst().result()).isEqualTo(MATCH);

		var conflict = item("아메리카노(ICE) 1\nㄴ샷 추가 1\n└시럽 추가 2", NAME, "ICE", null, List.of("샷 추가", "시럽 추가"), 1);
		var mixed = compare(complete(row, conflict), orders, PAIK);
		assertThat(mixed.items().getFirst().knownQuantity()).isEqualTo(1L);
		assertThat(mixed.items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void ambiguousModelOptionsAreNotDeduplicated() {
		assertReviewRequired("아메리카노(ICE) 1\nㄴ샷 추가 1\nㄴ시럽 추가 1",
				List.of("샷 추가", "샷추가", "시럽 추가"), 1, order(1, ICE, SHOT, SYRUP));
	}

	@Test
	void conflictingPaidOptionCount() {
		String raw = R15 + "\nㄴ에스프레소 1샷 추가 2";
		assertReviewRequired(raw, List.of("각얼음", "에스프레소 1샷 추가"), 1, order(1, ICE, SHOT));
	}

	@Test
	void contradictoryCountsSeparateOption() {
		String raw = "아메리카노(ICE) 1\nㄴ샷 추가 수량: 2\nㄴ시럽 추가 1";
		assertReviewRequired(raw, List.of("샷 추가", "시럽 추가"), 1, order(1, ICE, SHOT, SYRUP));
	}

	@Test
	void duplicatePaidOptionAcrossLineStyles() {
		String raw = "아메리카노(ICE) 1\n+샷 추가\nㄴ샷 추가 1\nㄴ시럽 추가 1";
		assertReviewRequired(raw, List.of("샷 추가", "시럽 추가"), 1, order(1, ICE, SHOT, SYRUP));
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICE) 1 +샷 추가\n└샷추가 1\nㄴ시럽 추가 1",
			"아메리카노(ICE) +샷 추가 +시럽 추가 +샷추가 1잔",
			"아메리카노(ICE) 1\n+샷 추가\nㄴ에스프레소 1샷 추가 1\nㄴ시럽 추가 1"})
	void repeatedOptionNamesRequireReviewEvenWhenTheModelReportsOnlyOne(String raw) {
		assertReviewRequired(raw, List.of("샷 추가", "시럽 추가"), 1, order(1, ICE, SHOT, SYRUP));
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICE) 1잔 +샷 추가 2 +시럽 추가 1", "아메리카노(ICE) 2 +샷 추가 1개 +시럽 추가"})
	void inlineOptionCountCannotOverrideOrHideAnItemCount(String raw) {
		assertReviewRequired(raw, List.of("샷 추가", "시럽 추가"), 1, order(1, ICE, SHOT, SYRUP));
	}

	@ParameterizedTest
	@ValueSource(strings = {"수량1개", "수량:1개", "수량 = 1 개", "수량\t01개", "수량: 01개", "수량：００１개",
			"수량 0개", "수량=00", "수량:-1개", "수량− 01", "수량 +1", "×0", "x01", "0", "01", "2",
			"수량: 1000개", "수량: 1.5개", "수량: 1,5개", "수량: ٢개", "수량: ?개", "수량:", "×?"})
	void inlineQuantityEvidenceCannotDisappear(String count) {
		assertReviewRequired("아메리카노(ICE) 2잔 +샷 추가 " + count + "\nㄴ시럽 추가 2",
				List.of("샷 추가", "시럽 추가"), 2, order(2, ICE, SHOT, SYRUP));
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICE) +샷 추가 수량: 2개", "아메리카노(ICE) +샷 추가 2개",
			"아메리카노(ICE) 0잔 +샷 추가 2개", "아메리카노(ICE) 02잔 +샷 추가 2개",
			"아메리카노(ICE) 수량2잔 +샷 추가 수량: 2개"})
	void optionQuantityCannotStandInForAnUnconfirmedDrinkCount(String raw) {
		assertReviewRequired(raw + "\nㄴ시럽 추가 2", List.of("샷 추가", "시럽 추가"), 2, order(2, ICE, SHOT, SYRUP));
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICE) 2잔 +샷 추가 500원", "아메리카노(ICE) 2잔 +샷 추가 단가 1,000원",
			"아메리카노(ICE) +샷 추가 2잔 품목코드 X-01", "아메리카노(ICE) 수량: 2 +샷 추가"})
	void confirmedDrinkCountAndNonQuantityNumbersStaySeparate(String raw) {
		var row = item(raw + "\nㄴ시럽 추가 2", NAME, "ICE", null, List.of("샷 추가", "시럽 추가"), 2);
		var input = input(COFFEE, order(2, ICE, SHOT, SYRUP));
		assertThat(compare(complete(row), input, PAIK).items().getFirst().result()).isEqualTo(MATCH);
	}

	@Test
	void inlineCountValidationUsesTheRecordedMatcherVersion() {
		var row = item("아메리카노(ICE) 2잔 +샷 추가 수량1개", NAME, "ICE", null, List.of("샷 추가"), 2);
		var input = input(menu(TEMP, SHOTS), order(2, ICE, SHOT));
		var legacy = ReceiptLayout.forAnalysis("matcher-v1", "receipt-v4-paik");
		assertThat(compare(complete(row), input, legacy).items().getFirst().result()).isEqualTo(MATCH);
		assertThat(compare(complete(row), input, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void incompleteOptionCoverageCannotBeAppliedToEveryDrink() {
		assertReviewRequired("아메리카노(ICE) 2\nㄴ샷 추가 1개\n└시럽 추가 2", List.of("샷 추가", "시럽 추가"),
				2, order(2, ICE, SHOT, SYRUP));
		assertReviewRequired("아메리카노(ICE) 2\nㄴ샷 추가 1\n└시럽 추가 1", List.of("샷 추가", "시럽 추가"),
				2, order(2, ICE, SHOT, SYRUP));
		assertReviewRequired("아메리카노(ICE) 2\nㄴ샷 추가\n└시럽 추가 2", List.of("샷 추가", "시럽 추가"),
				2, order(2, ICE, SHOT, SYRUP));
	}

	private static void assertReviewRequired(String raw, List<String> options, int count, OrderedItem order) {
		var valid = complete(item(raw, NAME, "ICE", null, options, count));
		var input = withLayout(input(COFFEE, order), PAIK);
		var result = ReceiptComparator.compare(valid, input);
		var line = valid.extraction().lines().getFirst();
		var edit = new LineEdit(1, line.kind(), Source.MODEL, line, count, new LineEdit.Decision.Auto());
		assertThat(ReceiptComparator.recompare(result.coverage(), List.of(edit), input)).isEqualTo(result);
		assertThat(result.lines().getFirst().extracted()).isEqualTo(line);
		assertThat(result.items()).singleElement().satisfies(compared -> {
			assertThat(compared.result()).isEqualTo(UNKNOWN);
			assertThat(compared.knownQuantity()).isZero();
			assertThat(compared.receiptQuantity()).isNull();
		});
		assertThat(result.lines().getFirst().matchStatus()).isEqualTo(AnalysisLineResult.MatchStatus.UNRESOLVED);
	}

	@Test
	void r10PrintedShotIsNotAFreeDefault() {
		var raw = R15 + "\nㄴ에스프레소 1샷 추가 1";
		var row = item(raw, NAME, "ICE", null, List.of("각얼음", "에스프레소 1샷 추가"), 1);
		var shot = compare(complete(row), input(COFFEE, order(1, ICE, SHOT)), PAIK);
		assertThat(shot.items().getFirst().result()).isEqualTo(MATCH);
		assertThat(shot.lines().getFirst().extracted().rawText()).isEqualTo(raw);
		assertThat(compare(complete(row), input(COFFEE, order(1, ICE)), PAIK)
			.items().getFirst().result()).isNotEqualTo(MATCH);
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 2})
	void onlyItemCountIsUsedWithSeparateOptionCounts(int count) {
		String raw = "아메리카노(ICED) " + count + "\nㄴ샷 추가 " + count + "\n└시럽 추가 " + count;
		var row = item(raw, NAME, "ICE", null, List.of("샷 추가", "시럽 추가"), count);
		row.put("rawItemName", "아메리카노(ICED)");
		var result = compare(complete(row), input(COFFEE, order(count, ICE, SHOT, SYRUP)), PAIK);
		assertThat(result.items().getFirst().receiptQuantity()).isEqualTo((long) count);
		assertThat(result.items().getFirst().result()).isEqualTo(MATCH);
	}

	@Test
	void paidOrUnreportedIceAndMissingOptionsNeverBecomeDefaults() {
		var input = input(COFFEE, order(1, ICE));
		for (String raw : List.of(R15 + " 500원", R15 + "\nㄴ각얼음 변경 1", R15 + "\nㄴ샷 추가 1\nㄴ샷 추가 1")) {
			var row = item(raw, NAME, "ICE", null, List.of("각얼음"), 1);
			assertThat(compare(complete(row), input, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
		}
		var noReport = item(R15, NAME, "ICE", null, List.of(), 1);
		var unread = item(R15, NAME, "ICE", null, null, 1);
		assertThat(compare(complete(noReport), input, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
		assertThat(compare(complete(unread), input, PAIK).items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@Test
	void repeatedLinesShortageAndSurplusUseItemQuantities() {
		var two = input(COFFEE, order(2, ICE));
		assertThat(compare(complete(r15(), r15()), two, PAIK).items().getFirst().result()).isEqualTo(MATCH);
		assertThat(compare(complete(r15()), two, PAIK).items().getFirst().result()).isEqualTo(MISMATCH);
		var extra = compare(complete(r15(), r15(), r15()), two, PAIK).items().getFirst();
		assertThat(extra.result()).isEqualTo(MISMATCH);
		assertThat(extra.receiptQuantity()).isEqualTo(3L);
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICED)\nㄴ샷 추가 1", "아메리카노(ICED)\nㄴ샷 추가 1잔", "아메리카노(ICED) 2\n샷 추가 1",
			"아메리카노(ICED) 1\nㄴ샷 추가 -1", "아메리카노(ICED) 1\nㄴ샷 추가\n1잔",
			"아메리카노(ICED) 1\nㄴ샷 추가 1\n2잔", "아메리카노(ICED) 1\nㄴ샷 추가 취소"})
	void ambiguousOptionNumbersCannotSupplyItemCount(String raw) {
		var row = item(raw, NAME, "ICE", null, List.of("샷 추가"), 1);
		var result = compare(complete(row), input(menu(TEMP, SHOTS), order(1, ICE, SHOT)), PAIK);
		assertThat(result.items().getFirst().knownQuantity()).isZero();
		assertThat(result.items().getFirst().result()).isEqualTo(UNKNOWN);
	}

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICED)라떼 1", "디카페인 아메리카노(ICED) 1", "아메리카노(SPICED) 1",
			"아메리카노(ICED) HOT 1", "아메리카노(ICED) 1\nㄴ다른메뉴 1"})
	void temperatureDoesNotEraseOtherNamesOrConflicts(String raw) {
		var row = item(raw, NAME, "ICE", null, List.of(), 1);
		var result = compare(complete(row), input(menu(TEMP), order(1, ICE)), PAIK);
		assertThat(result.items().getFirst().result()).isEqualTo(UNKNOWN);
	}
}
