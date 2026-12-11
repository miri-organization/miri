package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.ComparisonItem.Kind;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

/**
 * 매칭·불확실성·판정 규칙 테스트. 기대값은 계약서 §3 "매칭과 확인 불가 전파" 규칙 1~4와 §1의 CHECK 조건에서 도출했다.
 */
class ReceiptComparatorTests {

	private static final OrderCombination AMERICANO_ICE_COMBO = combination(AMERICANO, AMERICANO_ICE);

	private static final OrderCombination AMERICANO_HOT_COMBO = combination(AMERICANO, AMERICANO_HOT);

	private static final OrderCombination LATTE_ICE_TALL = combination(LATTE, LATTE_ICE, LATTE_TALL);

	private static final OrderCombination LATTE_ICE_GRANDE = combination(LATTE, LATTE_ICE, LATTE_GRANDE);

	@Nested
	class MenuAndOptionMatching {

		@Test
		void matchesMenuTemperatureAndQuantityFromReceiptText() {
			ReceiptComparison comparison = compare(americanoIce(1, 2),
					item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2));

			assertMatched(comparison.lines().get(0), AMERICANO_ICE_COMBO);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 2, 2, 2L, Result.MATCH);
		}

		@Test
		void ignoresSameNamedMenuOfAnotherCafe() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1));

			assertThat(comparison.lines().get(0).targetKey()).isEqualTo(TargetKey.of(AMERICANO_ICE_COMBO));
			assertThat(comparison.items()).extracting(item -> item.combination().menuId())
				.doesNotContain(OTHER_AMERICANO);
		}

		@Test
		void menuOnlyInAnotherCafeIsUnregisteredForThisCafe() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("녹차라떼 1", "녹차라떼", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(1), CandidateScope.ALL);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, null, Result.UNKNOWN);
		}

		@Test
		void sameNamedMenusInOneCafeStayUnresolved() {
			OrderedItem ordered = order(1, STRAWBERRY_A, "딸기라떼", 1, STRAWBERRY_A_ICE, "온도", "ICE");

			ReceiptComparison comparison = compare(ordered, item("딸기라떼 1", "딸기라떼", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET,
					combination(STRAWBERRY_A, STRAWBERRY_A_ICE));
			assertItem(comparison, combination(STRAWBERRY_A, STRAWBERRY_A_ICE), Kind.ORDERED, 1, 0, null,
					Result.UNKNOWN);
		}

		@Test
		void unregisteredMenuAffectsEveryOrderedCombination() {
			ReceiptComparison comparison = compare(new OrderedItem[] {americanoIce(1, 1), latte(2, 1, LATTE_ICE,
					"ICE", LATTE_TALL, "Tall")}, item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 카페 라떼 Tall 1", "카페 라떼", "ICE", "Tall", List.of(), 1),
					item("흑당 버블티 1", "흑당 버블티", null, null, List.of(), 1));

			assertUnresolved(comparison.lines().get(2), CandidateScope.ALL);
			assertThat(comparison.items()).allSatisfy(item -> assertThat(item.result()).isEqualTo(Result.UNKNOWN));
			assertThat(comparison.items()).extracting(ComparisonItem::knownQuantity).containsOnly(1L);
		}

		@Test
		void separatesHotAndIce() {
			ReceiptComparison comparison = compare(new OrderedItem[] {americanoIce(1, 1), americanoHot(2, 1)},
					item("HOT 아메리카노 1", "아메리카노", "HOT", null, List.of(), 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1));

			assertMatched(comparison.lines().get(0), AMERICANO_HOT_COMBO);
			assertMatched(comparison.lines().get(1), AMERICANO_ICE_COMBO);
			assertItem(comparison, AMERICANO_HOT_COMBO, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void hotBoughtInsteadOfOrderedIceIsExtraAndConfirmedMissing() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("HOT 아메리카노 1", "아메리카노", "HOT", null, List.of(), 1));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 0, 0L, Result.MISMATCH);
			assertItem(comparison, AMERICANO_HOT_COMBO, Kind.EXTRA, 0, 1, 1L, Result.MISMATCH);
		}

		@Test
		void missingRequiredSizeIsNotDefaulted() {
			ReceiptComparison comparison = compare(latte(1, 1, LATTE_ICE, "ICE", LATTE_TALL, "Tall"),
					item("ICE 카페 라떼 1", "카페 라떼", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, LATTE_ICE_TALL);
			assertItem(comparison, LATTE_ICE_TALL, Kind.ORDERED, 1, 0, null, Result.UNKNOWN);
		}

		@Test
		void singleChoiceRequiredGroupIsDeterminedWithoutDefaultFlag() {
			OrderedItem ordered = order(1, ICED_TEA, "아이스티", 1, ICED_TEA_ICE, "온도", "ICE");

			ReceiptComparison comparison = compare(ordered, item("아이스티 1", "아이스티", null, null, List.of(), 1));

			assertMatched(comparison.lines().get(0), combination(ICED_TEA, ICED_TEA_ICE));
			assertItem(comparison, combination(ICED_TEA, ICED_TEA_ICE), Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void unregisteredOptionLeavesOnlyThatMenusOrdersUnknown() {
			ReceiptComparison comparison = compare(
					new OrderedItem[] {americanoIce(1, 1), latte(2, 1, LATTE_ICE, "ICE", LATTE_TALL, "Tall")},
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 카페 라떼 Tall 1 +코코넛밀크 변경", "카페 라떼", "ICE", "Tall", List.of("코코넛밀크 변경"), 1));

			assertUnresolved(comparison.lines().get(1), CandidateScope.SUBSET, LATTE_ICE_TALL);
			assertItem(comparison, LATTE_ICE_TALL, Kind.ORDERED, 1, 0, null, Result.UNKNOWN);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void optionOfAnotherMenuIsNotAttached() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 휘핑 1", "아메리카노", "ICE", null, List.of("휘핑"), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, AMERICANO_ICE_COMBO);
			assertThat(comparison.items()).singleElement()
				.satisfies(item -> assertThat(item.result()).isEqualTo(Result.UNKNOWN));
		}

		@Test
		void selectionBreakingGroupLimitsIsNotASaleCombination() {
			ReceiptComparison comparison = compare(latte(1, 1, LATTE_ICE, "ICE", LATTE_TALL, "Tall"),
					item("ICE 카페 라떼 Tall Grande 1", "카페 라떼", "ICE", null, List.of("Tall", "Grande"), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, LATTE_ICE_TALL);
			assertThat(comparison.items()).hasSize(1);
		}

		@Test
		void discontinuedOptionIsNeitherDefaultedNorExtra() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("HOT 바닐라 라떼 1", "바닐라 라떼", "HOT", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(1), CandidateScope.NONE);
			assertThat(comparison.items()).extracting(ComparisonItem::kind).containsOnly(Kind.ORDERED);
		}

		@Test
		void optionOrderDoesNotChangeTheCombination() {
			OrderedItem first = new OrderedItem(1, OrderCombination.of(LATTE, List.of(LATTE_GRANDE, LATTE_ICE)),
					"카페 라떼", List.of(new OptionLabel(LATTE_ICE, "온도", "ICE"),
							new OptionLabel(LATTE_GRANDE, "사이즈", "Grande")), 1);
			OrderedItem second = latte(2, 2, LATTE_ICE, "ICE", LATTE_GRANDE, "Grande");

			ReceiptComparison comparison = compare(new OrderedItem[] {first, second},
					item("카페 라떼 Grande ICE 3", "카페 라떼", null, null, List.of("Grande", "ICE"), 3));

			assertMatched(comparison.lines().get(0), LATTE_ICE_GRANDE);
			assertItem(comparison, LATTE_ICE_GRANDE, Kind.ORDERED, 3, 3, 3L, Result.MATCH);
		}

		@Test
		void historicalOrderIsIdentifiedBySnapshotAfterRename() {
			OrderedItem ordered = order(1, MATCHA, "말차라떼", 1, MATCHA_ICE, "온도", "ICE");

			ReceiptComparison comparison = compare(ordered, item("ICE 말차라떼 1", "말차라떼", "ICE", null, List.of(), 1));

			assertMatched(comparison.lines().get(0), combination(MATCHA, MATCHA_ICE));
			ComparisonItem item = comparison.items().get(0);
			assertThat(item.menuName()).isEqualTo("말차라떼");
			assertThat(item.optionLabels()).containsExactly(new OptionLabel(MATCHA_ICE, "온도", "ICE"));
			assertThat(item.result()).isEqualTo(Result.MATCH);
		}

		@Test
		void historicalOrderOfDiscontinuedMenuIsValidatedBySnapshot() {
			OrderedItem ordered = order(1, SEASON, "시즌 라떼", 2, SEASON_ICE, "온도", "ICE");

			ReceiptComparison comparison = compare(ordered,
					item("ICE 시즌 라떼 2", "시즌 라떼", "ICE", null, List.of(), 2));

			assertMatched(comparison.lines().get(0), combination(SEASON, SEASON_ICE));
			assertItem(comparison, combination(SEASON, SEASON_ICE), Kind.ORDERED, 2, 2, 2L, Result.MATCH);
		}

		@Test
		void discontinuedMenuThatWasNotOrderedIsNotExtra() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 시즌 라떼 1", "시즌 라떼", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(1), CandidateScope.NONE);
			assertThat(comparison.items()).hasSize(1);
		}

		@Test
		void orderedOptionWithoutEvidenceOrCatalogIsNotConfirmed() {
			// 카탈로그 입력에 없는 주문 메뉴는 대안을 알 수 없으므로 주문 스냅샷의 옵션도 근거가 있어야 한다.
			OrderedItem ordered = order(1, 999L, "단종 라떼", 1, 99901L, "온도", "ICE");

			ReceiptComparison unevidenced = compare(ordered, item("단종 라떼 1", "단종 라떼", null, null, List.of(), 1));
			ReceiptComparison evidenced = compare(ordered,
					item("ICE 단종 라떼 1", "단종 라떼", "ICE", null, List.of(), 1));

			assertUnresolved(unevidenced.lines().get(0), CandidateScope.SUBSET, combination(999L, 99901L));
			assertMatched(evidenced.lines().get(0), combination(999L, 99901L));
		}

		@Test
		void temperatureSplitMenuIsFoundByItsBaseName() {
			OrderedItem ordered = order(1, SPLIT_ICE, "카페 아메리카노 (ICE)", 1, SPLIT_ICE_ICE, "온도", "ICE",
					SPLIT_ICE_GRANDE, "사이즈", "Grande");

			ReceiptComparison comparison = compare(ordered,
					item("ICE 카페 아메리카노 Grande 1", "카페 아메리카노", "ICE", "Grande", List.of(), 1));

			assertMatched(comparison.lines().get(0), combination(SPLIT_ICE, SPLIT_ICE_ICE, SPLIT_ICE_GRANDE));
		}

		@Test
		void temperatureSplitMenuWithoutTemperatureStaysUnresolved() {
			OrderedItem ordered = order(1, SPLIT_ICE, "카페 아메리카노 (ICE)", 1, SPLIT_ICE_ICE, "온도", "ICE",
					SPLIT_ICE_GRANDE, "사이즈", "Grande");

			ReceiptComparison comparison = compare(ordered,
					item("카페 아메리카노 Grande 1", "카페 아메리카노", null, "Grande", List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET,
					combination(SPLIT_ICE, SPLIT_ICE_ICE, SPLIT_ICE_GRANDE));
		}

		@Test
		void normalizedNameMissingFromRawTextIsNotTrusted() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아아 1", "아메리카노", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.ALL);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 0, null, Result.UNKNOWN);
		}

		@Test
		void quantityMissingFromRawTextIsNotSummed() {
			ReceiptComparison comparison = compare(americanoIce(1, 3),
					item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 3));

			assertMatched(comparison.lines().get(0), AMERICANO_ICE_COMBO);
			assertThat(comparison.lines().get(0).quantity()).isEqualTo(3);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 3, 0, null, Result.UNKNOWN);
		}

		@Test
		void quantityIsNotReadFromPricesOrMenuNames() {
			ReceiptComparison comparison = compare(americanoIce(1, 4),
					item("ICE 아메리카노 4,500", "아메리카노", "ICE", null, List.of(), 4),
					item("ICE 아메리카노 1.5", "아메리카노", "ICE", null, List.of(), 1));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 4, 0, null, Result.UNKNOWN);
		}

		@Test
		void optionsMissingFromRawTextAreNotUsedToConfirm() {
			OrderedItem ordered = order(1, MOCHA, "카페 모카", 1, MOCHA_ICE, "온도", "ICE", MOCHA_WHIP, "토핑", "휘핑");

			ReceiptComparison comparison = compare(ordered,
					item("ICE 카페 모카 1", "카페 모카", "ICE", null, List.of("휘핑"), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET,
					combination(MOCHA, MOCHA_ICE, MOCHA_WHIP));
			assertThat(comparison.items().get(0).result()).isEqualTo(Result.UNKNOWN);
		}

		@Test
		void evidencedOptionalOptionMatches() {
			OrderedItem ordered = order(1, MOCHA, "카페 모카", 1, MOCHA_ICE, "온도", "ICE", MOCHA_WHIP, "토핑", "휘핑");

			ReceiptComparison comparison = compare(ordered,
					item("ICE 카페 모카 +휘핑 1", "카페 모카", "ICE", null, List.of("휘핑"), 1));

			assertMatched(comparison.lines().get(0), combination(MOCHA, MOCHA_ICE, MOCHA_WHIP));
		}

		@Test
		void emptyOptionsDoNotProveAbsenceOfOptionalOptions() {
			OrderedItem ordered = order(1, MOCHA, "카페 모카", 1, MOCHA_ICE, "온도", "ICE");

			ReceiptComparison comparison = compare(ordered,
					item("ICE 카페 모카 1", "카페 모카", "ICE", null, List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, combination(MOCHA, MOCHA_ICE));
		}

	}

	@Nested
	class QuantityAndUncertainty {

		@Test
		void sumsLinesOfTheSameCombination() {
			ReceiptComparison comparison = compare(americanoIce(1, 3),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 3, 3, 3L, Result.MATCH);
		}

		@Test
		void nullQuantityOfIdentifiedCombinationKeepsLowerBound() {
			ReceiptComparison comparison = compare(americanoIce(1, 3),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 아메리카노 ?", "아메리카노", "ICE", null, List.of(), null, "QUANTITY_UNCLEAR"));

			assertMatched(comparison.lines().get(1), AMERICANO_ICE_COMBO);
			assertThat(comparison.lines().get(1).quantity()).isNull();
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 3, 1, null, Result.UNKNOWN);
		}

		@Test
		void unreadQuantityIsNotDefaultedEvenWhenRawTextHasOne() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1?", "아메리카노", "ICE", null, List.of(), null, "QUANTITY_UNCLEAR"));

			assertMatched(comparison.lines().get(0), AMERICANO_ICE_COMBO);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 0, null, Result.UNKNOWN);
		}

		@Test
		void distinguishesNullOptionsFromEmptyOptions() {
			ReceiptComparison unclear = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, null, 1));
			ReceiptComparison none = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1));

			assertUnresolved(unclear.lines().get(0), CandidateScope.SUBSET, AMERICANO_ICE_COMBO);
			assertThat(unclear.items().get(0).result()).isEqualTo(Result.UNKNOWN);
			assertMatched(none.lines().get(0), AMERICANO_ICE_COMBO);
			assertThat(none.items().get(0).result()).isEqualTo(Result.MATCH);
		}

		@Test
		void optionAttachmentUnclearBlocksConfirmation() {
			ReceiptComparison comparison = compare(americanoIce(1, 1), item("ICE 아메리카노 1 +샷", "아메리카노", "ICE",
					null, List.of("샷"), 1, "OPTION_ATTACHMENT_UNCLEAR"));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, AMERICANO_ICE_COMBO);
			assertThat(comparison.lines().get(0).extracted().options()).containsExactly("샷");
		}

		@Test
		void unassignedOptionLineAffectsEveryOrderedCombination() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1), unassignedOption("+샷 추가", "샷 추가"));

			assertUnresolved(comparison.lines().get(1), CandidateScope.ALL);
			assertThat(comparison.lines().get(1).quantity()).isNull();
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, null, Result.UNKNOWN);
		}

		@Test
		void croppedLineNarrowsButDoesNotConfirm() {
			ReceiptComparison comparison = compare(
					new OrderedItem[] {americanoIce(1, 1), latte(2, 1, LATTE_ICE, "ICE", LATTE_TALL, "Tall")},
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1, "CROPPED_OR_BLURRED"),
					item("ICE 카페 라떼 Tall 1", "카페 라떼", "ICE", "Tall", List.of(), 1));

			assertUnresolved(comparison.lines().get(0), CandidateScope.SUBSET, AMERICANO_ICE_COMBO);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 0, null, Result.UNKNOWN);
			assertItem(comparison, LATTE_ICE_TALL, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void unresolvedNonOrderedLineIsNone() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("자몽에이드 2", "자몽에이드", null, null, null, 2));

			assertUnresolved(comparison.lines().get(1), CandidateScope.NONE);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void subsetAffectsOnlyItsCandidatesAndIsNotAddedTwice() {
			ReceiptComparison comparison = compare(
					new OrderedItem[] {americanoIce(1, 1), latte(2, 2, LATTE_ICE, "ICE", LATTE_TALL, "Tall"),
							latte(3, 2, LATTE_ICE, "ICE", LATTE_GRANDE, "Grande")},
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("ICE 카페 라떼 2", "카페 라떼", "ICE", null, List.of(), 2));

			assertUnresolved(comparison.lines().get(1), CandidateScope.SUBSET, LATTE_ICE_TALL, LATTE_ICE_GRANDE);
			assertItem(comparison, LATTE_ICE_TALL, Kind.ORDERED, 2, 0, null, Result.UNKNOWN);
			assertItem(comparison, LATTE_ICE_GRANDE, Kind.ORDERED, 2, 0, null, Result.UNKNOWN);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 1, 1L, Result.MATCH);
		}

		@Test
		void partialAddsSystemLineThatAffectsEveryOrderedCombination() {
			ReceiptComparison comparison = compare(americanoIce(1, 2),
					partial(item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2), region("CROPPED_OR_BLURRED")));

			assertThat(comparison.lines()).extracting(AnalysisLineResult::lineNo).containsExactly(1, 2, 101);
			AnalysisLineResult system = comparison.lines().get(2);
			assertThat(system.source()).isEqualTo(Source.SYSTEM);
			assertThat(system.extracted()).isNull();
			assertUnresolved(system, CandidateScope.ALL);
			assertUnresolved(comparison.lines().get(1), CandidateScope.ALL);
			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 2, 2, null, Result.UNKNOWN);
		}

	}

	@Nested
	class ComparisonResults {

		@Test
		void completeShortPurchaseIsMismatchWithConfirmedQuantity() {
			ReceiptComparison comparison = compare(americanoIce(1, 3),
					item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 3, 2, 2L, Result.MISMATCH);
		}

		@Test
		void completeWithoutTheCombinationIsConfirmedMissing() {
			ReceiptComparison comparison = compare(new OrderedItem[] {americanoIce(1, 1), americanoHot(2, 2)},
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1));

			assertItem(comparison, AMERICANO_HOT_COMBO, Kind.ORDERED, 2, 0, 0L, Result.MISMATCH);
		}

		@Test
		void partialBelowOrderedIsUnknown() {
			ReceiptComparison comparison = compare(americanoIce(1, 3),
					partial(item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1)));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 3, 1, null, Result.UNKNOWN);
		}

		@Test
		void partialEqualToOrderedIsStillUnknown() {
			ReceiptComparison comparison = compare(americanoIce(1, 2),
					partial(item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2)));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 2, 2, null, Result.UNKNOWN);
		}

		@Test
		void partialAboveOrderedIsMismatchWithoutReceiptQuantity() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					partial(item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2)));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 2, null, Result.MISMATCH);
		}

		@Test
		void confirmedExcessWithUnknownTotalKeepsReceiptQuantityNull() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 2", "아메리카노", "ICE", null, List.of(), 2),
					item("ICE 아메리카노 ?", "아메리카노", "ICE", null, List.of(), null, "QUANTITY_UNCLEAR"));

			assertItem(comparison, AMERICANO_ICE_COMBO, Kind.ORDERED, 1, 2, null, Result.MISMATCH);
		}

		@Test
		void extraWithConfirmedQuantityIsMismatch() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("자몽에이드 2", "자몽에이드", null, null, List.of(), 2));

			assertItem(comparison, combination(ADE, ADE_ICE), Kind.EXTRA, 0, 2, 2L, Result.MISMATCH);
			ComparisonItem extra = comparison.items().get(1);
			assertThat(extra.menuName()).isEqualTo("자몽에이드");
			assertThat(extra.optionLabels()).containsExactly(new OptionLabel(ADE_ICE, "온도", "ICE"));
		}

		@Test
		void extraWithUnknownQuantityIsUnknown() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("자몽에이드 ?", "자몽에이드", null, null, List.of(), null, "QUANTITY_UNCLEAR"));

			assertItem(comparison, combination(ADE, ADE_ICE), Kind.EXTRA, 0, 0, null, Result.UNKNOWN);
		}

		@Test
		void unidentifiedLinesNeverCreateExtraItems() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("흑당 버블티 1", "흑당 버블티", null, null, List.of(), 1),
					item("자몽에이드 2", "자몽에이드", null, null, null, 2), unassignedOption("+샷", "샷"));

			assertThat(comparison.items()).extracting(ComparisonItem::kind).containsExactly(Kind.ORDERED);
			assertThat(comparison.items().get(0).knownQuantity()).isZero();
		}

		@Test
		void extraReceiptQuantityIsUnknownWhileAnyLineIsUnresolved() {
			ReceiptComparison comparison = compare(americanoIce(1, 1),
					item("자몽에이드 2", "자몽에이드", null, null, List.of(), 2),
					item("ICE 아메리카노 1", "아메리카노", null, null, List.of(), 1));

			assertItem(comparison, combination(ADE, ADE_ICE), Kind.EXTRA, 0, 2, null, Result.MISMATCH);
		}

		@Test
		void ordersItemsByOrderedThenTargetKeyRegardlessOfInputOrder() {
			List<OrderedItem> orders = new ArrayList<>(List.of(americanoIce(1, 1), americanoHot(2, 1),
					latte(3, 1, LATTE_ICE, "ICE", LATTE_TALL, "Tall"), order(4, ICED_TEA, "아이스티", 1, ICED_TEA_ICE,
							"온도", "ICE")));
			Valid valid = complete(item("자몽에이드 1", "자몽에이드", null, null, List.of(), 1),
					item("ICE 아메리카노 1", "아메리카노", "ICE", null, List.of(), 1),
					item("HOT 아메리카노 1", "아메리카노", "HOT", null, List.of(), 1));
			ReceiptComparison expected = ReceiptComparator.compare(valid,
					new ComparisonInput(CAFE, orders, catalog()));
			Random random = new Random(84);
			for (int i = 0; i < 5; i++) {
				Collections.shuffle(orders, random);
				List<CatalogMenu> catalog = new ArrayList<>(catalog());
				Collections.shuffle(catalog, random);
				assertThat(ReceiptComparator.compare(valid, new ComparisonInput(CAFE, orders, catalog)))
					.isEqualTo(expected);
			}
			List<ComparisonItem> ordered = expected.items().stream().filter(item -> item.kind() == Kind.ORDERED)
				.toList();
			assertThat(ordered).extracting(ComparisonItem::targetKey).isSorted();
			assertThat(expected.items().subList(0, ordered.size())).isEqualTo(ordered);
			assertThat(expected.items().get(expected.items().size() - 1).kind()).isEqualTo(Kind.EXTRA);
		}

		@Test
		void orderedDisplayUsesTheFirstOrderedSnapshot() {
			OrderedItem later = order(9, AMERICANO, "아메리카노 (새 이름)", 1, AMERICANO_ICE, "온도", "아이스");
			OrderedItem first = americanoIce(3, 2);

			ReceiptComparison comparison = compare(new OrderedItem[] {later, first},
					item("ICE 아메리카노 3", "아메리카노", "ICE", null, List.of(), 3));

			ComparisonItem item = comparison.items().get(0);
			assertThat(item.menuName()).isEqualTo("아메리카노");
			assertThat(item.optionLabels()).containsExactly(new OptionLabel(AMERICANO_ICE, "온도", "ICE"));
			assertThat(item.orderedQuantity()).isEqualTo(3);
			assertThat(item.result()).isEqualTo(Result.MATCH);
		}

	}

	// ---- 도우미 ----

	@SafeVarargs
	private static ReceiptComparison compare(OrderedItem ordered, java.util.Map<String, Object>... lines) {
		return compare(new OrderedItem[] {ordered}, lines);
	}

	@SafeVarargs
	private static ReceiptComparison compare(OrderedItem[] ordered, java.util.Map<String, Object>... lines) {
		return ReceiptComparator.compare(complete(lines), input(ordered));
	}

	private static ReceiptComparison compare(OrderedItem ordered, Valid valid) {
		return ReceiptComparator.compare(valid, input(ordered));
	}

	static void assertMatched(AnalysisLineResult line, OrderCombination combination) {
		assertThat(line.matchStatus()).isEqualTo(MatchStatus.MATCHED);
		assertThat(line.targetKey()).isEqualTo(TargetKey.of(combination));
		assertThat(line.candidateScope()).isEqualTo(CandidateScope.NONE);
		assertThat(line.candidateKeys()).isEmpty();
	}

	static void assertUnresolved(AnalysisLineResult line, CandidateScope scope, OrderCombination... candidates) {
		assertThat(line.matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
		assertThat(line.targetKey()).isNull();
		assertThat(line.candidateScope()).isEqualTo(scope);
		assertThat(line.candidateKeys()).containsExactlyInAnyOrderElementsOf(
				java.util.Arrays.stream(candidates).map(TargetKey::of).toList());
	}

	static void assertItem(ReceiptComparison comparison, OrderCombination combination, Kind kind, long ordered,
			long known, Long receipt, Result result) {
		assertThat(comparison.items()).filteredOn(item -> item.combination().equals(combination)).singleElement()
			.satisfies(item -> {
				assertThat(item.kind()).as("kind").isEqualTo(kind);
				assertThat(item.orderedQuantity()).as("ordered").isEqualTo(ordered);
				assertThat(item.knownQuantity()).as("known").isEqualTo(known);
				assertThat(item.receiptQuantity()).as("receipt").isEqualTo(receipt);
				assertThat(item.result()).as("result").isEqualTo(result);
			});
	}

}
