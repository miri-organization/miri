package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.order;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.opt;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.temperature;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.FakeReceiptImageAnalyzer;
import com.miri.backend.receipt.analysis.FakeReceiptImageAnalyzer.Scenario;
import com.miri.backend.receipt.analysis.ReceiptExtractionValidator;
import com.miri.backend.receipt.analysis.ReceiptImageInput;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.ComparisonItem.Kind;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

/**
 * Task 8-4a의 Fake 응답을 검증기 → 비교기 순서로 통과시킨다. 카탈로그는 Fake 메뉴명을 쓰는 단일 카페다(카페 아메리카노·
 * 카페 라떼는 온도 HOT·ICE, 아이스티는 온도 HOT·ICE로 필수 옵션을 확인해야 하는 메뉴).
 */
class FakeFixtureComparisonTests {

	private static final long CAFE = 3L;

	private static final OrderCombination AMERICANO_ICE = OrderCombination.of(301L, List.of(30102L));

	private static final OrderCombination LATTE_HOT = OrderCombination.of(302L, List.of(30201L));

	private static final OrderCombination LATTE_ICE = OrderCombination.of(302L, List.of(30202L));

	private static final OrderCombination TEA_ICE = OrderCombination.of(303L, List.of(30302L));

	private static final ReceiptImageInput INPUT = new ReceiptImageInput(new byte[] {1}, "image/png", 1, "p1");

	private static ComparisonInput input() {
		List<CatalogMenu> catalog = List.of(
				new CatalogMenu(301L, CAFE, "카페 아메리카노", true,
						List.of(temperature(3011, opt(30101, "HOT"), opt(30102, "ICE")))),
				new CatalogMenu(302L, CAFE, "카페 라떼", true,
						List.of(temperature(3021, opt(30201, "HOT"), opt(30202, "ICE")))),
				new CatalogMenu(303L, CAFE, "아이스티", true,
						List.of(temperature(3031, opt(30301, "HOT"), opt(30302, "ICE")))));
		List<OrderedItem> orders = List.of(order(1, 301L, "카페 아메리카노", 3, 30102L, "온도", "ICE"),
				order(2, 302L, "카페 라떼", 1, 30201L, "온도", "HOT"), order(3, 302L, "카페 라떼", 2, 30202L, "온도", "ICE"),
				order(4, 303L, "아이스티", 1, 30302L, "온도", "ICE"));
		return new ComparisonInput(CAFE, orders, catalog);
	}

	@ParameterizedTest
	@EnumSource(value = Scenario.class, names = {"NORMAL", "SAME_COMBINATION_LINES", "HOT_ICE_SPLIT",
			"REQUIRED_OPTION_MISSING", "UNREGISTERED_OPTION", "QUANTITY_NULL", "PARTIAL"})
	void everyValidFakeResponseProducesAConsistentComparison(Scenario scenario) {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(scenario), input());

		assertThat(comparison.items()).filteredOn(item -> item.kind() == Kind.ORDERED).hasSize(4);
		assertThat(comparison.lines()).allSatisfy(line -> assertThat(line.matchStatus()).isNotEqualTo(MatchStatus.EXCLUDED));
	}

	@Test
	void normalMatchesOnlyAmericanoAndConfirmsOtherMissing() {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(Scenario.NORMAL), input());

		assertResult(comparison, AMERICANO_ICE, 2, 2L, Result.MISMATCH);
		assertResult(comparison, LATTE_HOT, 0, 0L, Result.MISMATCH);
		assertResult(comparison, TEA_ICE, 0, 0L, Result.MISMATCH);
	}

	@Test
	void sameCombinationLinesAreSummed() {
		assertResult(ReceiptComparator.compare(fake(Scenario.SAME_COMBINATION_LINES), input()), AMERICANO_ICE, 3, 3L,
				Result.MATCH);
	}

	@Test
	void hotAndIceLatteAreComparedSeparately() {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(Scenario.HOT_ICE_SPLIT), input());

		assertResult(comparison, LATTE_HOT, 1, 1L, Result.MATCH);
		assertResult(comparison, LATTE_ICE, 2, 2L, Result.MATCH);
	}

	@Test
	void requiredTemperatureMissingIsUnknownForOrderedCandidate() {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(Scenario.REQUIRED_OPTION_MISSING), input());

		assertThat(comparison.lines().get(0).candidateScope()).isEqualTo(CandidateScope.SUBSET);
		assertThat(comparison.lines().get(0).candidateKeys()).containsExactly(TargetKey.of(TEA_ICE));
		assertResult(comparison, TEA_ICE, 0, null, Result.UNKNOWN);
		assertResult(comparison, AMERICANO_ICE, 0, 0L, Result.MISMATCH);
	}

	@Test
	void unregisteredOptionIsUnknownForLatteOrders() {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(Scenario.UNREGISTERED_OPTION), input());

		assertThat(comparison.lines().get(0).candidateKeys())
			.containsExactlyInAnyOrder(TargetKey.of(LATTE_HOT), TargetKey.of(LATTE_ICE));
		assertResult(comparison, LATTE_ICE, 0, null, Result.UNKNOWN);
		assertResult(comparison, AMERICANO_ICE, 0, 0L, Result.MISMATCH);
	}

	@Test
	void nullQuantityIsUnknown() {
		assertResult(ReceiptComparator.compare(fake(Scenario.QUANTITY_NULL), input()), AMERICANO_ICE, 0, null,
				Result.UNKNOWN);
	}

	@Test
	void partialIsUnknownEvenForOtherOrders() {
		ReceiptComparison comparison = ReceiptComparator.compare(fake(Scenario.PARTIAL), input());

		assertThat(comparison.lines()).extracting(AnalysisLineResult::lineNo).containsExactly(1, 2, 101);
		assertThat(comparison.items()).extracting(ComparisonItem::result).containsOnly(Result.UNKNOWN);
		assertResult(comparison, AMERICANO_ICE, 2, null, Result.UNKNOWN);
	}

	private static Valid fake(Scenario scenario) {
		AnalysisOutcome outcome = new FakeReceiptImageAnalyzer(scenario).analyze(INPUT);
		ExtractionValidationResult result = ReceiptExtractionValidator
			.validate(((AnalysisOutcome.Success) outcome).jsonUtf8());
		assertThat(result).isInstanceOf(Valid.class);
		return (Valid) result;
	}

	private static void assertResult(ReceiptComparison comparison, OrderCombination combination, long known,
			Long receipt, Result result) {
		assertThat(comparison.items()).filteredOn(item -> item.combination().equals(combination)).singleElement()
			.satisfies(item -> {
				assertThat(item.knownQuantity()).as("known").isEqualTo(known);
				assertThat(item.receiptQuantity()).as("receipt").isEqualTo(receipt);
				assertThat(item.result()).as("result").isEqualTo(result);
			});
	}

}
