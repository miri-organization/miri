package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.complete;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.item;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

class ReceiptEvidenceRegressionTests {

	private static final long CAFE_ID = 11L;

	@Test
	void literalCatalogNameWinsOverAShorterModelProposal() {
		var tea = new CatalogMenu(1, CAFE_ID, "보리차", true, List.of());
		var larger = new CatalogMenu(2, CAFE_ID, "커다란 보리차", true, List.of());
		var row = item("커다란 보리차 ×2", "보리차", null, null, List.of(), 2);
		row.put("rawItemName", larger.name());

		var result = compare(List.of(order(tea), order(larger)), List.of(tea, larger), row);

		assertThat(itemFor(result, tea).knownQuantity()).isZero();
		assertThat(itemFor(result, larger).result()).isEqualTo(Result.MATCH);
	}

	@Test
	void aShortNameAtTheEndOfAnUnregisteredMenuIsNotConfirmed() {
		var tea = new CatalogMenu(1, CAFE_ID, "보리차", true, List.of());
		var result = compare(List.of(order(tea)), List.of(tea),
				item("달콤한 보리차 2잔", "보리차", null, null, List.of(), 2));

		assertThat(itemFor(result, tea).result()).isEqualTo(Result.UNKNOWN);
		assertThat(itemFor(result, tea).knownQuantity()).isZero();
	}

	@Test
	void explicitTemperatureInAnExactSplitMenuNameStillProvidesEvidence() {
		var menu = new CatalogMenu(3, CAFE_ID, "보리차 (ICE)", true,
				List.of(new CatalogGroup(301, "온도", 1, 1, List.of(new CatalogOption(302, "ICE", true)))));
		var row = item("보리차 (ICE) 2개", menu.name(), "ICE", null, List.of(), 2);

		var result = compare(List.of(order(menu, new OptionLabel(302, "온도", "ICE"))), List.of(menu), row);

		assertThat(itemFor(result, menu).result()).isEqualTo(Result.MATCH);
	}

	@ParameterizedTest
	@ValueSource(strings = {"품목코드 2", "단가 2원", "조정 + 2개", "할인 2%", "2.5개", "02"})
	void moneyCodesSignedValuesAndDecimalsDoNotConfirmQuantity(String reading) {
		var tea = new CatalogMenu(1, CAFE_ID, "보리차", true, List.of());
		var row = item("보리차 " + reading, "보리차", null, null, List.of(), 2);

		var result = compare(List.of(order(tea)), List.of(tea), row);

		assertThat(itemFor(result, tea).knownQuantity()).isZero();
		assertThat(itemFor(result, tea).result()).isEqualTo(Result.UNKNOWN);
	}

	@Test
	void optionalGroupsWithoutEvidenceAffectOnlyOrdersForThatMenu() {
		var coffee = new CatalogMenu(4, CAFE_ID, "아메리카노", true,
				List.of(new CatalogGroup(401, "토핑", 0, 1, List.of(new CatalogOption(402, "샷 추가", true)))));
		var tea = new CatalogMenu(1, CAFE_ID, "보리차", true, List.of());
		var result = compare(List.of(order(coffee), order(tea)), List.of(coffee, tea),
				item("아메리카노 2잔", "아메리카노", null, null, List.of(), 2),
				item("보리차 2잔", "보리차", null, null, List.of(), 2));

		assertThat(result.lines().getFirst().candidateScope()).isEqualTo(CandidateScope.SUBSET);
		assertThat(itemFor(result, coffee).result()).isEqualTo(Result.UNKNOWN);
		assertThat(itemFor(result, tea).result()).isEqualTo(Result.MATCH);
	}

	@Test
	void bothOptionsCanBeConfirmedWhenEachHasItsOwnLiteralOccurrence() {
		var menu = new CatalogMenu(5, CAFE_ID, "라떼", true, List.of(new CatalogGroup(501, "시럽", 0, 2,
				List.of(new CatalogOption(502, "바닐라", true), new CatalogOption(503, "라이트 바닐라", true)))));
		var order = order(menu, new OptionLabel(502, "시럽", "바닐라"), new OptionLabel(503, "시럽", "라이트 바닐라"));
		var result = compare(List.of(order), List.of(menu),
				item("라떼 +바닐라 +라이트 바닐라 2잔", "라떼", null, null, List.of("바닐라", "라이트 바닐라"), 2));

		assertThat(itemFor(result, menu).result()).isEqualTo(Result.MATCH);
	}

	private static OrderedItem order(CatalogMenu menu, OptionLabel... options) {
		var labels = List.of(options);
		return new OrderedItem(menu.menuId(), OrderCombination.of(menu.menuId(), labels.stream().map(OptionLabel::optionId).toList()),
				menu.name(), labels, 2);
	}

	@SafeVarargs
	private static ReceiptComparison compare(List<OrderedItem> orders, List<CatalogMenu> menus, Map<String, Object>... rows) {
		return ReceiptComparator.compare(complete(rows), new ComparisonInput(CAFE_ID, orders, menus));
	}

	private static ComparisonItem itemFor(ReceiptComparison comparison, CatalogMenu menu) {
		return comparison.items().stream().filter(item -> item.combination().menuId() == menu.menuId())
			.findFirst().orElseThrow();
	}

}
