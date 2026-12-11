package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.complete;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.item;
import static com.miri.backend.receipt.comparison.ComparisonFixtures.partial;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

/**
 * PR #13 독립 검증에서 재현된 오확정 6건과 그 주변의 정상 매칭. 모든 입력은 V1 검증기를 통과한 결과로 만들고 공개 진입점
 * {@link ReceiptComparator#compare}로만 비교한다. 기대값은 영수증 원문을 사람이 읽은 결과로 정했다.
 */
class ReceiptMisconfirmationRegressionTests {

	private static final long CAFE_ID = 21L;

	private static final CatalogMenu TEA = new CatalogMenu(1, CAFE_ID, "산딸기차", true, List.of());

	// 아메리카노: 온도(필수 단일), 샷 추가(선택 단일: 샷 추가·2샷 추가), 시럽 추가(선택 단일)
	private static final CatalogMenu AMERICANO = new CatalogMenu(2, CAFE_ID, "아메리카노", true, List.of(
			new CatalogGroup(20, "온도", 1, 1, List.of(opt(201, "HOT"), opt(202, "ICE"))),
			new CatalogGroup(21, "샷 추가", 0, 1, List.of(opt(211, "샷 추가"), opt(212, "2샷 추가"))),
			new CatalogGroup(22, "시럽 추가", 0, 1, List.of(opt(221, "시럽 추가")))));

	// 빽사이즈 아메리카노: 온도 ICE 하나. 샷 옵션은 이 메뉴에 없다.
	private static final CatalogMenu LARGE = new CatalogMenu(3, CAFE_ID, "빽사이즈 아메리카노", true,
			List.of(new CatalogGroup(30, "온도", 1, 1, List.of(opt(301, "ICE")))));

	private static final CatalogMenu LATTE = new CatalogMenu(4, CAFE_ID, "카페 라떼", true, List.of(
			new CatalogGroup(40, "온도", 1, 1, List.of(opt(401, "HOT"), opt(402, "ICE"))),
			new CatalogGroup(41, "사이즈", 1, 1, List.of(opt(403, "Tall"), opt(404, "Grande")))));

	private static final List<CatalogMenu> CATALOG = List.of(TEA, AMERICANO, LARGE, LATTE);

	@Nested
	class MenuName {

		@Test
		void trailingUnregisteredWordAfterAShortMenuNameIsNotConfirmed() {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 프라페 2잔", TEA.name(), null, null, List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void exactMenuNameWithQuantityStillMatches() {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 2잔", TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		@Test
		void priceAndCodeAnnotationsAreNotAnotherItemName() {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order),
					item("산딸기차 2잔 · 단가 3,000원 품목코드 731", TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

	}

	@Nested
	class Options {

		@Test
		void twoPrintedOptionsOfOneSingleSelectionGroupAreNotConfirmedAsOne() {
			var order = order(AMERICANO, 1, 2, 202, 211, 221);
			var result = compare(List.of(order), item("아메리카노 ICE +샷 추가 +2샷 추가 +시럽 추가 2잔",
					AMERICANO.name(), "ICE", null, List.of("샷 추가", "시럽 추가"), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void printedOptionOfAnotherMenuBlocksThePlainCombination() {
			var order = order(LARGE, 1, 2, 301);
			var result = compare(List.of(order),
					item("빽사이즈 아메리카노 ICE +2샷 추가 2잔", LARGE.name(), "ICE", null, List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void printedButUnreportedOptionOfTheSameMenuIsNotIgnored() {
			var plain = order(AMERICANO, 1, 2, 202);
			var result = compare(List.of(plain),
					item("아메리카노 ICE +시럽 추가 2잔", AMERICANO.name(), "ICE", null, List.of(), 2));

			assertThat(result.lines().getFirst().matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
			assertUnknown(itemOf(result, plain));
		}

		@Test
		void everyPrintedOptionReportedAndOwnedByTheMenuStillMatches() {
			var order = order(AMERICANO, 1, 2, 202, 212, 221);
			var plain = order(LARGE, 2, 1, 301);
			var result = compare(List.of(order, plain),
					item("아메리카노 ICE +2샷 추가 +시럽 추가 2잔", AMERICANO.name(), "ICE", null,
							List.of("2샷 추가", "시럽 추가"), 2),
					item("빽사이즈 아메리카노 ICE 1잔", LARGE.name(), "ICE", null, List.of(), 1));

			assertMatched(result, 0, order);
			assertMatched(result, 1, plain);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
			assertConfirmed(itemOf(result, plain), 1, Result.MATCH);
		}

		@Test
		void cancelledOptionIsNotPurchaseEvidenceButOtherEvidenceStillScopesCandidates() {
			var withSyrup = order(AMERICANO, 1, 2, 202, 211, 221);
			var shotOnly = order(AMERICANO, 2, 2, 202, 211);
			var hot = order(AMERICANO, 3, 1, 201);
			var latte = order(LATTE, 4, 1, 401, 403);
			var result = compare(List.of(withSyrup, shotOnly, hot, latte),
					item("아메리카노 ICE 2잔 +샷 추가 +시럽 추가 취소", AMERICANO.name(), "ICE", null,
							List.of("샷 추가", "시럽 추가"), 2),
					item("카페 라떼 HOT Tall 1잔", LATTE.name(), "HOT", "Tall", List.of(), 1));

			// ICE 근거는 남아 HOT 주문은 후보가 아니다. 영수증에 HOT 줄이 없으므로 확정 누락이다.
			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, withSyrup, shotOnly);
			assertUnknown(itemOf(result, withSyrup));
			assertUnknown(itemOf(result, shotOnly));
			assertConfirmed(itemOf(result, hot), 0, Result.MISMATCH);
			assertMatched(result, 1, latte);
			assertConfirmed(itemOf(result, latte), 1, Result.MATCH);
		}

		@Test
		void cancelledOptionIsNotConfirmedEvenWhenTheModelDropsIt() {
			var shotOnly = order(AMERICANO, 1, 2, 202, 211);
			var result = compare(List.of(shotOnly), item("아메리카노 ICE 2잔 +샷 추가 +시럽 추가 취소",
					AMERICANO.name(), "ICE", null, List.of("샷 추가"), 2));

			assertThat(result.lines().getFirst().matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
			assertUnknown(itemOf(result, shotOnly));
		}

		@Test
		void uncancelledOptionsStillMatch() {
			var order = order(AMERICANO, 1, 2, 202, 211, 221);
			var result = compare(List.of(order), item("아메리카노 ICE 2잔 +샷 추가 +시럽 추가", AMERICANO.name(),
					"ICE", null, List.of("샷 추가", "시럽 추가"), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		@Test
		void temperatureAndSizeStillMatch() {
			var iceGrande = order(LATTE, 1, 1, 402, 404);
			var hotTall = order(LATTE, 2, 2, 401, 403);
			var result = compare(List.of(iceGrande, hotTall),
					item("카페 라떼 ICE Grande 1잔", LATTE.name(), "ICE", "Grande", List.of(), 1),
					item("카페 라떼 HOT Tall 2잔", LATTE.name(), "HOT", "Tall", List.of(), 2));

			assertMatched(result, 0, iceGrande);
			assertMatched(result, 1, hotTall);
			assertConfirmed(itemOf(result, iceGrande), 1, Result.MATCH);
			assertConfirmed(itemOf(result, hotTall), 2, Result.MATCH);
		}

	}

	@Nested
	class Quantity {

		@ParameterizedTest
		@ValueSource(strings = {"산딸기차 환불 (2잔)", "산딸기차 반품: [2잔]", "산딸기차 2잔 환불", "산딸기차 반품 2잔"})
		void refundedOrReturnedCountIsNotPurchasedQuantity(String raw) {
			var order = order(TEA, 1, 1);
			var result = compare(List.of(order), item(raw, TEA.name(), null, null, List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void purchaseAndRefundOnSeparateLinesAreNotSummed() {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 2잔", TEA.name(), null, null, List.of(), 2),
					item("산딸기차 환불 (1잔)", TEA.name(), null, null, List.of(), 1));

			assertMatched(result, 0, order);
			assertLine(result, 1, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isEqualTo(2);
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.UNKNOWN);
		}

		@Test
		void purchaseAndRefundOnOneLineAreNotSummed() {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 3잔 환불 1잔", TEA.name(), null, null, List.of(), 3));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void partialReceiptStillPropagatesTheConfirmedLowerBound() {
			var order = order(TEA, 1, 1);
			var result = ReceiptComparator.compare(
					partial(item("산딸기차 수량: 2", TEA.name(), null, null, List.of(), 2)), input(List.of(order)));

			assertMatched(result, 0, order);
			assertThat(result.lines().getLast().lineNo()).isEqualTo(AnalysisLineResult.SYSTEM_LINE_NO);
			assertThat(result.lines().getLast().candidateScope()).isEqualTo(CandidateScope.ALL);
			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isEqualTo(2);
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.MISMATCH);
		}

		@ParameterizedTest
		@ValueSource(strings = {"환불 (2잔)", "반품: [2잔]", "취소 [2]", "반품 (2)"})
		void taggedNegativeCountIsNotReadAsQuantity(String reading) {
			assertThat(ReceiptText.containsQuantity("산딸기차 " + reading, 2, List.of("산딸기차"))).isFalse();
		}

	}

	/**
	 * 원문 검증은 후보 조합이 0개·1개·여러 개인 모든 분기에 같게 적용된다. 각 사례는 모델 보고가 만드는 후보 개수만
	 * 다르고, 사람이 읽은 기대 결과는 같다.
	 */
	@Nested
	class CandidateCountIndependence {

		/** 단일 선택 그룹의 {@code 샷 추가}와 {@code 2샷 추가}가 함께 인쇄됐다. 어느 샷 주문도 배제하거나 확정할 수 없다. */
		@ParameterizedTest(name = "{0}")
		@MethodSource(CASES + "conflictingShotReports")
		void conflictingPrintedOptionsKeepEveryAffectedOrderUncertain(String candidates, String raw,
				List<String> reported) {
			var oneShot = order(AMERICANO, 1, 2, 202, 211);
			var twoShots = order(AMERICANO, 2, 2, 202, 212);
			var result = compare(List.of(oneShot, twoShots), item(raw, AMERICANO.name(), "ICE", null, reported, 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, oneShot, twoShots);
			assertUnknown(itemOf(result, oneShot));
			assertUnknown(itemOf(result, twoShots));
		}

		/** 메뉴명 뒤에 미등록 품목명이 붙었다. 어느 품목인지 모르므로 영수증의 다른 주문도 확정하지 않는다. */
		@ParameterizedTest(name = "{0}")
		@MethodSource(CASES + "unexplainedSuffixReports")
		void unexplainedItemWordPropagatesToEveryOrder(String candidates, CatalogMenu menu, String raw,
				List<String> reported, long... optionIds) {
			var named = order(menu, 1, 2, optionIds);
			var unrelated = order(TEA, 2, 1);
			var result = compare(List.of(named, unrelated), item(raw, menu.name(), "ICE", null, reported, 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, named));
			assertUnknown(itemOf(result, unrelated));
		}

	}

	static Stream<Arguments> conflictingShotReports() {
		return Stream.of(
				Arguments.of("후보 0개", "아메리카노 ICE +샷 추가 +2샷 추가 2잔", List.of("샷 추가", "2샷 추가")),
				Arguments.of("후보 1개", "아메리카노 ICE +샷 추가 +2샷 추가 +시럽 추가 2잔", List.of("샷 추가", "시럽 추가")),
				Arguments.of("후보 여러 개", "아메리카노 ICE +샷 추가 +2샷 추가 2잔", List.of("샷 추가")));
	}

	static Stream<Arguments> unexplainedSuffixReports() {
		return Stream.of(
				Arguments.of("후보 0개", AMERICANO, "아메리카노 프라페 ICE +샷 추가 +2샷 추가 2잔", List.of("샷 추가", "2샷 추가"),
						new long[] {202}),
				Arguments.of("후보 1개", LARGE, "빽사이즈 아메리카노 프라페 ICE 2잔", List.of(), new long[] {301}),
				Arguments.of("후보 여러 개", AMERICANO, "아메리카노 프라페 ICE 2잔", List.of(), new long[] {202}));
	}

	@Nested
	class SignsAndCodes {

		@ParameterizedTest
		@ValueSource(strings = {"-", "−", "–", "—", "‒", "‐", "﹣", "－"})
		void minusLikeSignBeforeACountIsNotAPurchasedQuantity(String sign) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + sign + "2잔", TEA.name(), null, null, List.of(), 2));

			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isZero();
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.UNKNOWN);
		}

		@ParameterizedTest
		@ValueSource(strings = {"2잔 | 품목코드 A731", "2잔 | 상품코드: B-12", "2잔 품목 코드 #X9"})
		void explicitlyLabeledAlphanumericItemCodeIsNotAnotherItemName(String body) {
			var order = order(LARGE, 1, 2, 301);
			var result = compare(List.of(order), item("빽사이즈 아메리카노 ICE " + body, LARGE.name(), "ICE", null,
					List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		@ParameterizedTest
		@ValueSource(strings = {"2잔 | A731", "2잔 | 품목코드 A731 프라페"})
		void unlabeledOrTrailingWordsAroundACodeStayUnexplained(String body) {
			var order = order(LARGE, 1, 2, 301);
			var result = compare(List.of(order), item("빽사이즈 아메리카노 ICE " + body, LARGE.name(), "ICE", null,
					List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, order));
		}

		@Test
		void englishRefundLineNeitherRaisesThePartialLowerBoundNorErasesThePurchase() {
			var order = order(TEA, 1, 1);
			var result = ReceiptComparator.compare(partial(item("산딸기차 2잔", TEA.name(), null, null, List.of(), 2),
					item("산딸기차 1잔 REFUNDED", TEA.name(), null, null, List.of(), 1)), input(List.of(order)));

			assertMatched(result, 0, order);
			assertLine(result, 1, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, order);
			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isEqualTo(2);
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.MISMATCH);
		}

	}

	/**
	 * 같은 원문은 메뉴·온도·사이즈·옵션·수량·취소 판정에서 같게 해석된다. 표시된 품목코드는 어떤 근거도 되지 않고, 검증되지
	 * 않은 모델 보고값은 원문을 지우지 못한다.
	 */
	@Nested
	class EvidenceConsistency {

		@Test
		void codeCannotSupplyAnUnprintedTemperature() {
			var hot = order(LATTE, 1, 2, 401, 403);
			var ice = order(LATTE, 2, 2, 402, 403);
			var result = compare(List.of(hot, ice),
					item("카페 라떼 Tall 2잔 | 품목코드 ICE-731", LATTE.name(), "ICE", "Tall", List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, hot, ice);
			assertUnknown(itemOf(result, hot));
			assertUnknown(itemOf(result, ice));
		}

		@Test
		void codeCannotSupplyAnUnprintedSize() {
			var tall = order(LATTE, 1, 2, 402, 403);
			var grande = order(LATTE, 2, 2, 402, 404);
			var result = compare(List.of(tall, grande),
					item("카페 라떼 ICE 2잔 | 상품코드 Tall-731", LATTE.name(), "ICE", "Tall", List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, tall, grande);
			assertUnknown(itemOf(result, tall));
			assertUnknown(itemOf(result, grande));
		}

		/** 코드 값만 바꾼 입력은 코드가 없는 입력과 비교 결과가 같다(불변 조건 1·2). */
		@ParameterizedTest
		@ValueSource(strings = {"| 품목코드 A731", "| 품목코드 ICE-731", "| 품목코드 HOT-731", "| 상품코드 Tall-731",
				"| 상품코드: Grande-1", "| 품목코드 VOID-731", "| 품목코드 CANCEL-2", "| 품목코드 REFUND-3",
				"품목 코드 #X2", "| 코드 2", "| 품목코드 A-2"})
		void changingOnlyTheCodeValueNeverChangesTheComparison(String code) {
			for (Scenario scenario : SCENARIOS) {
				var baseline = scenario.compare("");
				var withCode = scenario.compare(" " + code);

				assertThat(summary(withCode)).as("%s %s", scenario.raw(), code).isEqualTo(summary(baseline));
			}
		}

		/**
		 * 원문 {@code 아메리카노 프라페 ICE 2잔}. 모델이 {@code 프라페}를 옵션·사이즈로 보고하든 말든, 불확실 이슈가 있든
		 * 없든 독립적인 옵션 근거가 없으므로 미식별 품목이다(확정 정책 1·2·3·5, 불변 조건 3).
		 */
		@ParameterizedTest(name = "{0}")
		@MethodSource(CASES + "modelReportsOfAnUnknownWord")
		void unverifiedModelValuesCannotHideAnUnknownWord(String description, String size, List<String> options,
				String[] issues) {
			var named = order(AMERICANO, 1, 2, 202);
			var unrelated = order(TEA, 2, 1);
			var result = compare(List.of(named, unrelated),
					item("아메리카노 프라페 ICE 2잔", AMERICANO.name(), "ICE", size, options, 2, issues));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, named));
			assertUnknown(itemOf(result, unrelated));
		}

		/**
		 * 원문의 명시적인 {@code +} 추가 표기는 모델 보고·불확실 이슈와 관계없이 같은 메뉴의 후보로만 남고 확정되지 않는다.
		 * 다른 확정 주문에는 불확실성이 퍼지지 않는다(확정 정책 4·5).
		 */
		@ParameterizedTest(name = "{0}")
		@MethodSource(CASES + "modelReportsOfAnUnknownWord")
		void unknownAddOnStaysWithTheSameMenuWhateverTheModelReports(String description, String size,
				List<String> options, String[] issues) {
			var plain = order(LARGE, 1, 2, 301);
			var unrelated = order(TEA, 2, 1);
			var result = compare(List.of(plain, unrelated), item("빽사이즈 아메리카노 ICE +프라페 2잔", LARGE.name(), "ICE",
					size, options, 2, issues),
					item("산딸기차 1잔", TEA.name(), null, null, List.of(), 1));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, plain);
			assertUnknown(itemOf(result, plain));
			assertConfirmed(itemOf(result, unrelated), 1, Result.MATCH);
		}

		/**
		 * Codex 독립 감사 {@code verifiableCandidateSubsetDoesNotPoisonAnotherNamedOrder}의 입력을 확정 정책으로 다시 판정한다.
		 * 그 감사는 모델이 보고한 {@code 토핑불명}만으로 SUBSET을 기대했다(이전 정책). 이제 원문에 {@code +} 표기가 없으면
		 * ALL이고, 있으면 SUBSET이며 다른 확정 주문에 불확실성이 퍼지지 않는다.
		 */
		@ParameterizedTest(name = "{0}")
		@ValueSource(strings = {"산딸기차 토핑불명 2", "산딸기차 +토핑불명 2"})
		void reportedUnknownToppingNeedsAnExplicitAddOnMarkToStayWithItsMenu(String raw) {
			var chrysanthemum = new CatalogMenu(5, CAFE_ID, "국화차", true, List.of());
			var tea = order(TEA, 1, 2);
			var other = order(chrysanthemum, 2, 2);
			var result = ReceiptComparator.compare(complete(item(raw, TEA.name(), null, null, List.of("토핑불명"), 2),
					item("국화차 2개", chrysanthemum.name(), null, null, List.of(), 2)),
					new ComparisonInput(CAFE_ID, List.of(tea, other), List.of(TEA, chrysanthemum)));

			assertUnknown(itemOf(result, tea));
			if (raw.contains("+")) {
				assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, tea);
				assertConfirmed(itemOf(result, other), 2, Result.MATCH);
			}
			else {
				assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
				assertThat(itemOf(result, other).result()).isEqualTo(Result.UNKNOWN);
				assertThat(itemOf(result, other).receiptQuantity()).isNull();
			}
		}

		@ParameterizedTest
		@ValueSource(strings = {"−×2", "–x2", "-×2", "− ×2", "−[2잔]", "(−2잔)", "—2잔"})
		void signBeforeAMarkedCountIsNotAPurchasedQuantity(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertThat(result.lines().getFirst().matchStatus()).isEqualTo(MatchStatus.MATCHED);
			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isZero();
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.UNKNOWN);
		}

		@ParameterizedTest
		@ValueSource(strings = {"×2", "x2", "X2", "수량: 2", "2잔", "[2잔]"})
		void unsignedCountStillConfirmsQuantity(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		@Test
		void labeledCodeAndUnrelatedRefundKeepARealPartialLowerBound() {
			var order = order(TEA, 1, 1);
			var result = ReceiptComparator.compare(
					partial(item("산딸기차 ×2 | 품목코드 A731", TEA.name(), null, null, List.of(), 2),
							item("산딸기차 1잔 REFUNDED", TEA.name(), null, null, List.of(), 1)),
					input(List.of(order)));

			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isEqualTo(2);
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.MISMATCH);
		}

		@Test
		void separatorLeftByARemovedCodeDoesNotJoinWordsIntoNewEvidence() {
			var plain = order(AMERICANO, 1, 2, 202);
			var withShot = order(AMERICANO, 2, 2, 202, 211);
			var result = compare(List.of(plain, withShot),
					item("아메리카노 ICE +샷 품목코드 A1 추가 2잔", AMERICANO.name(), "ICE", null, List.of("샷 추가"), 2));

			assertThat(result.lines().getFirst().matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
			assertUnknown(itemOf(result, withShot));
		}

	}

	/**
	 * 근거 표현이 원문의 단어 경계·줄 경계·수량 문맥을 잃지 않는다. PR #13 정책 경계 재검증의 실패 5건(붙여 쓴 코드 표시,
	 * LF·CRLF를 넘는 추가 표기, 띄어 쓴 부호·배수 수량)과 그 불변 조건.
	 */
	@Nested
	class BoundaryAndContext {

		private static final CatalogMenu CHRYSANTHEMUM = new CatalogMenu(5, CAFE_ID, "국화차", true, List.of());

		/** {@code ICE품목코드 A731}에는 독립된 ICE가 없다. 코드 표시를 걷어 내도 ICE 근거가 생기지 않는다. */
		@Test
		void codeLabelJoinedToAWordIsNotRemovedIntoANewTemperature() {
			var ice = order(AMERICANO, 1, 2, 202);
			var hot = order(AMERICANO, 2, 2, 201);
			var result = compare(List.of(ice, hot),
					item("아메리카노 2잔 ICE품목코드 A731", AMERICANO.name(), "ICE", null, List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, ice));
			assertUnknown(itemOf(result, hot));
		}

		@Test
		void codeLabelJoinedToAWordIsNotRemovedIntoANewSize() {
			var tall = order(LATTE, 1, 2, 402, 403);
			var grande = order(LATTE, 2, 2, 402, 404);
			var result = compare(List.of(tall, grande),
					item("카페 라떼 ICE 2잔 Tall상품코드 B-12", LATTE.name(), "ICE", "Tall", List.of(), 2));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, tall));
			assertUnknown(itemOf(result, grande));
		}

		/**
		 * 근거 표현에서 독립 표기로 찾히는 값은 원문에서도 독립 표기다(불변 조건 1·2). 코드 표시가 앞 단어에 붙었는지, 표시와
		 * 값 사이가 어떤지, 값 뒤에 무엇이 붙었는지를 모두 바꿔 본다.
		 */
		@Test
		void evidenceNeverCreatesATokenThatTheRawTextDoesNotHave() {
			List<String> values = List.of("ICE", "HOT", "Tall", "샷 추가", "아메리카노", "취소", "2");
			int checked = 0;
			for (String word : values) {
				for (String joiner : List.of("", " ", "(", "\n")) {
					for (String label : List.of("품목코드", "상품코드", "코드", "품목 코드")) {
						for (String separator : List.of("", " ", ": ", "#", "\n")) {
							for (String code : List.of("A731", "ICE-731", "7", "A731ICE", "A731 ICE", "A731잔")) {
								String raw = "아메리카노 " + word + joiner + label + separator + code;
								String evidence = ReceiptText.evidence(raw);
								for (String value : values) {
									if (ReceiptText.contains(evidence, value)) {
										assertThat(ReceiptText.contains(raw, value)).as("%s -> %s : %s", raw, evidence,
												value).isTrue();
									}
								}
								checked++;
							}
						}
					}
				}
			}
			assertThat(checked).isEqualTo(7 * 4 * 4 * 5 * 6);
		}

		/** 다음 줄(또는 필드)의 다른 품목은 앞 품목의 {@code +} 추가 표기가 아니다. 모델 보고와 관계없이 같다. */
		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r", " ", " | "})
		void addOnStopsAtALineBoundaryAndAnotherItemMakesTheLineUnknown(String boundary) {
			var tea = order(TEA, 1, 2);
			var other = order(CHRYSANTHEMUM, 2, 2);
			for (List<String> options : Arrays.asList(List.of("토핑불명"), List.<String>of(), null)) {
				for (String[] issues : List.of(new String[0], new String[] {"OPTIONS_UNCLEAR"})) {
					var result = ReceiptComparator.compare(
							complete(item("산딸기차 +토핑불명" + boundary + "국화차 2잔", TEA.name(), null, null, options, 2,
									issues)),
							new ComparisonInput(CAFE_ID, List.of(tea, other), List.of(TEA, CHRYSANTHEMUM)));

					assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
					assertUnknown(itemOf(result, tea));
					assertUnknown(itemOf(result, other));
				}
			}
		}

		/** 같은 줄이라도 추가 표기 안에 다른 메뉴명이 있으면 품목별 근거를 나눌 수 없다. */
		@Test
		void anotherMenuNameInsideAnAddOnMakesTheLineUnknown() {
			var tea = order(TEA, 1, 2);
			var other = order(CHRYSANTHEMUM, 2, 2);
			var result = ReceiptComparator.compare(
					complete(item("산딸기차 +토핑불명 국화차 2잔", TEA.name(), null, null, List.of("토핑불명"), 2)),
					new ComparisonInput(CAFE_ID, List.of(tea, other), List.of(TEA, CHRYSANTHEMUM)));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(result, other));
		}

		/** 한 품목의 옵션이 다음 줄로 넘어간 표기는 줄바꿈 형식과 관계없이 같은 판정이다(불변 조건 4·7). */
		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r"})
		void wrappedOptionLineMeansTheSameWhateverTheLineBreak(String lineBreak) {
			var order = order(AMERICANO, 1, 2, 202, 212, 221);
			var options = List.of("2샷 추가", "시럽 추가");
			var spaced = compare(List.of(order),
					item("아메리카노 ICE +2샷 추가 +시럽 추가 2잔", AMERICANO.name(), "ICE", null, options, 2));
			var wrapped = compare(List.of(order), item("아메리카노 ICE" + lineBreak + "+2샷 추가" + lineBreak
					+ "+시럽 추가 2잔", AMERICANO.name(), "ICE", null, options, 2));

			assertMatched(wrapped, 0, order);
			assertConfirmed(itemOf(wrapped, order), 2, Result.MATCH);
			assertThat(summary(wrapped)).isEqualTo(summary(spaced));
		}

		/** 표기 내부의 띄어쓰기 차이는 허용하지만 줄바꿈으로 나뉜 글자는 하나의 품목명으로 잇지 않는다. */
		@Test
		void menuNameIsNotJoinedAcrossALineBreak() {
			var order = order(TEA, 1, 2);
			var spaced = compare(List.of(order), item("산딸기 차 2잔", TEA.name(), null, null, List.of(), 2));
			var broken = compare(List.of(order), item("산딸기\n차 2잔", TEA.name(), null, null, List.of(), 2));

			assertConfirmed(itemOf(spaced, order), 2, Result.MATCH);
			assertLine(broken, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);
			assertUnknown(itemOf(broken, order));
		}

		/** 부호·공백·배수 표시·숫자·단위의 모든 띄어쓰기 조합에서 부호가 붙은 수량은 구매 하한이 되지 않는다(불변 조건 5). */
		@Test
		void signedMultiplierIsNeverAPurchaseWhateverTheSpacing() {
			var order = order(TEA, 1, 2);
			int checked = 0;
			for (String sign : List.of("-", "−", "–", "—", "﹣", "－")) {
				for (String multiplier : List.of("x", "X", "×", "")) {
					for (String first : List.of("", " ", "\t", " ( ")) {
						for (String second : List.of("", " ", "  ")) {
							for (String unit : List.of("잔", "", " 잔")) {
								String reading = sign + first + multiplier + second + "2" + unit;
								var result = compare(List.of(order),
										item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));
								var tea = itemOf(result, order);
								assertThat(tea.knownQuantity()).as(reading).isZero();
								assertThat(tea.receiptQuantity()).as(reading).isNull();
								assertThat(tea.result()).as(reading).isEqualTo(Result.UNKNOWN);
								checked++;
							}
						}
					}
				}
			}
			assertThat(checked).isEqualTo(6 * 4 * 4 * 3 * 3);
		}

		/** 지원하지 않는 기호가 수량 문맥에 있으면 안쪽 숫자만 꺼내 양수 수량으로 확정하지 않는다. */
		@ParameterizedTest
		@ValueSource(strings = {"✕ 2잔", "* 2잔", "~2잔", "2잔 (−1잔)", "×2 −×1"})
		void unsupportedOrSignedContextDoesNotConfirmAPositiveCount(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isZero();
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.UNKNOWN);
		}

		/** 양수 수량 표기는 띄어쓰기가 달라도 그대로 확정한다(불변 조건 7). */
		@ParameterizedTest
		@ValueSource(strings = {"x 2잔", "X 2잔", "× 2잔", "× 2", "( 2잔 )", "[ 2 잔 ]", "수량 : 2", "\t2잔"})
		void spacedPositiveCountStillConfirmsQuantity(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		/** 줄바꿈 뒤의 코드와 관련 없는 환불 줄이 있어도 PARTIAL 구매 하한은 유지된다(불변 조건 7). */
		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n"})
		void partialLowerBoundSurvivesACodeOnTheNextLine(String lineBreak) {
			var order = order(TEA, 1, 1);
			var result = ReceiptComparator.compare(
					partial(item("산딸기차 ×2" + lineBreak + "품목코드 VOID-731", TEA.name(), null, null, List.of(), 2),
							item("산딸기차 1잔 REFUNDED", TEA.name(), null, null, List.of(), 1)),
					input(List.of(order)));

			var tea = itemOf(result, order);
			assertThat(tea.knownQuantity()).isEqualTo(2);
			assertThat(tea.receiptQuantity()).isNull();
			assertThat(tea.result()).isEqualTo(Result.MISMATCH);
		}

	}

	/**
	 * 수량은 원문 위치마다 따로 읽는다. 한 추출 항목에 같은 품목이나 수량이 여러 위치에 있으면 값이 같아도 하나로 합치거나
	 * 더하지 않고 확정하지 않는다. 배수 표시 뒤의 부호도 수량 문맥으로 읽는다(PR #13 수량 경계 재검증).
	 */
	@Nested
	class QuantityOccurrences {

		private static final List<String> BOUNDARIES = List.of("\n", "\r\n", "\r", " ", " | ");

		/** {@code 산딸기차 1잔}이 한 추출 항목에 두 번: 1잔으로 확정하지도, 2잔으로 더하지도 않는다. */
		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r", " ", " | "})
		void sameItemAndQuantityPrintedTwiceInOneExtractionIsNotConfirmed(String boundary) {
			for (int ordered : List.of(1, 2)) {
				for (int reported : List.of(1, 2)) {
					var order = order(TEA, 1, ordered);
					var result = compare(List.of(order),
							item("산딸기차 1잔" + boundary + "산딸기차 1잔", TEA.name(), null, null, List.of(), reported));

					assertThat(result.lines().getFirst().quantity()).isEqualTo(reported);
					assertUnknown(itemOf(result, order));
				}
			}
		}

		@Test
		void sameItemWithDifferentQuantitiesOrWithoutASecondQuantityIsNotConfirmed() {
			for (String boundary : BOUNDARIES) {
				for (String raw : List.of("산딸기차 1잔" + boundary + "산딸기차 2잔", "산딸기차 2잔" + boundary + "산딸기차",
						"산딸기차" + boundary + "산딸기차 2잔")) {
					for (int reported : List.of(1, 2, 3)) {
						var order = order(TEA, 1, reported);
						var result = compare(List.of(order), item(raw, TEA.name(), null, null, List.of(), reported));

						assertUnknown(itemOf(result, order));
					}
				}
			}
		}

		/** 한 품목 표기 안에서도 수량 위치가 둘이면 같은 값이라도 어느 쪽이 구매 수량인지 정하지 않는다. */
		@ParameterizedTest
		@ValueSource(strings = {"2잔 [2잔]", "×2 2잔", "2잔 수량 2"})
		void twoQuantityPositionsWithTheSameValueAreNotMergedIntoOne(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertUnknown(itemOf(result, order));
		}

		/** 정상적으로 분리된 추출 항목의 같은 품목은 그대로 더한다. */
		@Test
		void sameItemInSeparateExtractionsIsStillSummed() {
			var order = order(TEA, 1, 2);
			var one = item("산딸기차 1잔", TEA.name(), null, null, List.of(), 1);
			var result = compare(List.of(order), one, one);

			assertMatched(result, 0, order);
			assertMatched(result, 1, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		/** PARTIAL에서도 분리된 항목은 하한에 더하고, 반복 인쇄된 항목은 하한에 더하지 않는다. */
		@Test
		void partialLowerBoundAddsSeparateExtractionsButNotARepeatedOne() {
			var order = order(TEA, 1, 1);
			var one = item("산딸기차 1잔", TEA.name(), null, null, List.of(), 1);
			var separate = ReceiptComparator.compare(partial(one, one), input(List.of(order)));
			var repeated = ReceiptComparator.compare(
					partial(one, item("산딸기차 1잔\n산딸기차 1잔", TEA.name(), null, null, List.of(), 1)),
					input(List.of(order)));

			assertThat(itemOf(separate, order).knownQuantity()).isEqualTo(2);
			assertThat(itemOf(separate, order).result()).isEqualTo(Result.MISMATCH);
			assertThat(itemOf(repeated, order).knownQuantity()).isEqualTo(1);
			assertThat(itemOf(repeated, order).receiptQuantity()).isNull();
			assertThat(itemOf(repeated, order).result()).isEqualTo(Result.UNKNOWN);
		}

		/** 배수 표시 앞뒤 어느 쪽에 부호가 있든, 공백이 어떻든 부호 있는 수량이 있으면 다른 양수 수량도 확정하지 않는다. */
		@Test
		void signAfterAMultiplierBlocksEveryPositiveCountWhateverTheSpacing() {
			var order = order(TEA, 1, 2);
			int checked = 0;
			for (String sign : List.of("-", "−", "–", "—", "﹣", "－")) {
				for (String multiplier : List.of("×", "x", "X")) {
					for (String first : List.of("", " ", "  ")) {
						for (String second : List.of("", " ")) {
							for (String unit : List.of("", "잔")) {
								String reading = "2잔 " + multiplier + first + sign + second + "1" + unit;
								var result = compare(List.of(order),
										item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));
								var tea = itemOf(result, order);
								assertThat(tea.result()).as(reading).isEqualTo(Result.UNKNOWN);
								assertThat(tea.knownQuantity()).as(reading).isZero();
								checked++;
							}
						}
					}
				}
			}
			assertThat(checked).isEqualTo(6 * 3 * 3 * 2 * 2);
		}

		/** 가격·할인·품목코드 숫자는 수량 위치가 아니어서 정상 수량 확정을 막지 않는다. */
		@ParameterizedTest
		@ValueSource(strings = {"2잔 500원", "2잔 · 할인 −500원", "×2 품목코드 12", "2잔 · 단가 3,000원", "2잔 | 품목코드 X-2"})
		void priceDiscountAndCodeNumbersAreNotQuantityPositions(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

	}

	/**
	 * 같은 메뉴가 한 추출 항목에 여러 번 인쇄되면 한 출현의 온도·사이즈·옵션 근거를 다른 출현에 적용하지 않는다. 후보를 좁히기
	 * 전에 그 메뉴의 주문 조합을 모두 남기고, 수량은 합산하지 않는다(PR #13 반복 품목 재검증).
	 */
	@Nested
	class RepeatedItems {

		private static final List<String> BOUNDARIES = List.of("\n", "\r\n", "\r", " ", " | ");

		private static final CatalogMenu YUJA = new CatalogMenu(6, CAFE_ID, "유자차", true,
				List.of(new CatalogGroup(60, "시럽", 0, 1, List.of(opt(601, "유자차 시럽")))));

		/** 첫 출현의 HOT은 둘째 출현의 온도가 아니다. ICE 주문을 0잔으로 확정하지 않는다. */
		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r", " ", " | "})
		void temperatureOfOneOccurrenceDoesNotRuleOutTheOther(String boundary) {
			var hot = order(LATTE, 1, 1, 401, 403);
			var ice = order(LATTE, 2, 1, 402, 403);
			var result = compare(List.of(hot, ice), item("카페 라떼 HOT Tall 1잔" + boundary + "카페 라떼 Tall 1잔",
					LATTE.name(), "HOT", "Tall", List.of(), 1));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, hot, ice);
			assertUnknown(itemOf(result, hot));
			assertUnknown(itemOf(result, ice));
		}

		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r", " ", " | "})
		void sizeOfOneOccurrenceDoesNotRuleOutTheOther(String boundary) {
			var tall = order(LATTE, 1, 1, 402, 403);
			var grande = order(LATTE, 2, 1, 402, 404);
			var result = compare(List.of(tall, grande), item("카페 라떼 ICE Tall 1잔" + boundary + "카페 라떼 ICE 1잔",
					LATTE.name(), "ICE", "Tall", List.of(), 1));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, tall, grande);
			assertUnknown(itemOf(result, tall));
			assertUnknown(itemOf(result, grande));
		}

		@ParameterizedTest
		@ValueSource(strings = {"\n", "\r\n", "\r", " ", " | "})
		void optionsOfOneOccurrenceDoNotRuleOutTheOther(String boundary) {
			var full = order(AMERICANO, 1, 1, 202, 211, 221);
			var plain = order(AMERICANO, 2, 1, 202);
			var result = compare(List.of(full, plain), item("아메리카노 ICE +샷 추가 +시럽 추가 1잔" + boundary
					+ "아메리카노 ICE 1잔", AMERICANO.name(), "ICE", null, List.of("샷 추가", "시럽 추가"), 1));

			assertLine(result, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, full, plain);
			assertUnknown(itemOf(result, full));
			assertUnknown(itemOf(result, plain));
		}

		/** 반복 품목에도 식별할 수 없는 글자가 있으면 기존대로 ALL이다. 다른 메뉴의 확정은 반복 품목과 무관하다. */
		@Test
		void repeatedItemKeepsTheAllPolicyAndDoesNotTouchOtherMenus() {
			var tea = order(TEA, 1, 2);
			var latte = order(LATTE, 2, 1, 401, 403);
			for (String boundary : BOUNDARIES) {
				var unknown = compare(List.of(tea, latte),
						item("산딸기차 1잔" + boundary + "산딸기차 프라페 1잔", TEA.name(), null, null, List.of(), 1));
				assertLine(unknown, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);

				var repeated = compare(List.of(tea, latte),
						item("산딸기차 1잔" + boundary + "산딸기차 1잔", TEA.name(), null, null, List.of(), 1),
						item("카페 라떼 HOT Tall 1잔", LATTE.name(), "HOT", "Tall", List.of(), 1));
				assertLine(repeated, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, tea);
				assertUnknown(itemOf(repeated, tea));
				assertConfirmed(itemOf(repeated, latte), 1, Result.MATCH);
			}
		}

		/** 별도 추출 항목은 각자의 근거를 쓴다. HOT 줄은 HOT에 더하고, 온도 없는 줄은 두 주문의 후보로 남는다. */
		@Test
		void separateExtractionsKeepTheirOwnEvidence() {
			var hot = order(LATTE, 1, 1, 401, 403);
			var ice = order(LATTE, 2, 1, 402, 403);
			var result = compare(List.of(hot, ice),
					item("카페 라떼 HOT Tall 1잔", LATTE.name(), "HOT", "Tall", List.of(), 1),
					item("카페 라떼 Tall 1잔", LATTE.name(), null, "Tall", List.of(), 1));

			assertMatched(result, 0, hot);
			assertThat(itemOf(result, hot).knownQuantity()).isEqualTo(1);
			assertThat(itemOf(result, hot).result()).isEqualTo(Result.UNKNOWN);
			assertUnknown(itemOf(result, ice));
		}

		/** 수량 라벨·구분자·공백·부호·숫자는 하나의 수량 문맥이다. 라벨 뒤 부호가 있으면 다른 양수 수량도 확정하지 않는다. */
		@Test
		void signAfterAQuantityLabelBlocksEveryPositiveCount() {
			var order = order(TEA, 1, 2);
			int checked = 0;
			for (String label : List.of("수량", "수량:", "수량 :", "수량=", "수량 =")) {
				for (String sign : List.of("-", "−", "–", "—", "﹣", "－")) {
					for (String space : List.of("", " ")) {
						for (String unit : List.of("", "잔")) {
							String reading = "2잔 " + label + space + sign + "1" + unit;
							var result = compare(List.of(order),
									item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));
							assertThat(itemOf(result, order).result()).as(reading).isEqualTo(Result.UNKNOWN);
							assertThat(itemOf(result, order).knownQuantity()).as(reading).isZero();
							checked++;
						}
					}
				}
			}
			assertThat(checked).isEqualTo(5 * 6 * 2 * 2);
		}

		/** 수량 단위·배수 표시·수량 라벨 어느 표식이든 부호가 붙은 수량은 같은 검사를 거친다(검사 우회 없음). */
		@ParameterizedTest
		@ValueSource(strings = {"2잔 −1잔", "2잔 ×−1", "2잔 −×1", "2잔 x −1", "2잔 수량 −1", "2잔 수량: −1잔",
				"수량 −1 2잔", "×−1 2잔"})
		void everyQuantityMarkerGoesThroughTheSameSignCheck(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertUnknown(itemOf(result, order));
		}

		@ParameterizedTest
		@ValueSource(strings = {"수량 2", "수량: 2", "수량 = 2", "수량=2", "수량 : 2"})
		void unsignedQuantityLabelStillConfirms(String reading) {
			var order = order(TEA, 1, 2);
			var result = compare(List.of(order), item("산딸기차 " + reading, TEA.name(), null, null, List.of(), 2));

			assertMatched(result, 0, order);
			assertConfirmed(itemOf(result, order), 2, Result.MATCH);
		}

		/** 옵션명 {@code 유자차 시럽} 안의 {@code 유자차}는 품목 출현이 아니고, 메뉴명을 걷어 내도 옵션 근거가 남는다. */
		@Test
		void menuNameInsideARegisteredOptionNameIsNotAnotherOccurrence() {
			var withSyrup = order(YUJA, 1, 2, 601);
			var input = new ComparisonInput(CAFE_ID, List.of(withSyrup), List.of(YUJA));

			var matched = ReceiptComparator.compare(
					complete(item("유자차 +유자차 시럽 2잔", YUJA.name(), null, null, List.of("유자차 시럽"), 2)), input);
			assertMatched(matched, 0, withSyrup);
			assertConfirmed(itemOf(matched, withSyrup), 2, Result.MATCH);

			// 메뉴명이 옵션명 안에만 있으면 품목 이름 근거가 없다.
			var optionOnly = ReceiptComparator.compare(
					complete(item("+유자차 시럽 2잔", YUJA.name(), null, null, List.of("유자차 시럽"), 2)), input);
			assertLine(optionOnly, 0, MatchStatus.UNRESOLVED, CandidateScope.ALL);

			// 옵션 밖의 메뉴명이 둘이면 반복 품목이다.
			var repeated = ReceiptComparator.compare(complete(item("유자차 +유자차 시럽 1잔 | 유자차 1잔", YUJA.name(),
					null, null, List.of("유자차 시럽"), 1)), input);
			assertLine(repeated, 0, MatchStatus.UNRESOLVED, CandidateScope.SUBSET, withSyrup);
			assertUnknown(itemOf(repeated, withSyrup));
		}

	}

	private static final String CASES = "com.miri.backend.receipt.comparison.ReceiptMisconfirmationRegressionTests#";

	/** 모델의 옵션 보고({@code ["프라페"]}·{@code []}·null)와 옵션 불확실 이슈(없음·두 종류)의 모든 조합, 사이즈 분류. */
	static Stream<Arguments> modelReportsOfAnUnknownWord() {
		Map<String, List<String>> reports = new LinkedHashMap<>();
		reports.put("옵션 보고", List.of("프라페"));
		reports.put("옵션 빈 배열", List.of());
		reports.put("옵션 null", null);
		Map<String, String[]> issues = new LinkedHashMap<>();
		issues.put("이슈 없음", new String[0]);
		issues.put("OPTIONS_UNCLEAR", new String[] {"OPTIONS_UNCLEAR"});
		issues.put("OPTION_ATTACHMENT_UNCLEAR", new String[] {"OPTION_ATTACHMENT_UNCLEAR"});
		Stream.Builder<Arguments> cases = Stream.builder();
		reports.forEach((report, options) -> issues.forEach((issue, codes) ->
				cases.add(Arguments.of(report + ", " + issue, null, options, codes))));
		cases.add(Arguments.of("사이즈로 보고", "프라페", List.of(), new String[0]));
		return cases.build();
	}

	/** 코드 불변 조건에 쓰는 기준 입력. 코드는 원문 끝에 붙인다. */
	private record Scenario(String raw, String name, String temperature, String size, List<String> options,
			int quantity, List<OrderedItem> orders) {

		ReceiptComparison compare(String suffix) {
			return ReceiptMisconfirmationRegressionTests.compare(orders,
					item(raw + suffix, name, temperature, size, options, quantity));
		}

	}

	private static final List<Scenario> SCENARIOS = List.of(
			new Scenario("카페 라떼 HOT Tall 2잔", LATTE.name(), "HOT", "Tall", List.of(), 2,
					List.of(order(LATTE, 1, 2, 401, 403), order(LATTE, 2, 2, 402, 403))),
			new Scenario("카페 라떼 Tall 2잔", LATTE.name(), "ICE", "Tall", List.of(), 2,
					List.of(order(LATTE, 1, 2, 401, 403), order(LATTE, 2, 2, 402, 403))),
			new Scenario("아메리카노 ICE +샷 추가 +시럽 추가 2잔", AMERICANO.name(), "ICE", null, List.of("샷 추가", "시럽 추가"), 2,
					List.of(order(AMERICANO, 1, 2, 202, 211, 221))),
			new Scenario("아메리카노 ICE 2잔 +샷 추가 +시럽 추가 취소", AMERICANO.name(), "ICE", null,
					List.of("샷 추가", "시럽 추가"), 2, List.of(order(AMERICANO, 1, 2, 202, 211, 221))),
			new Scenario("산딸기차 ×2", TEA.name(), null, null, List.of(), 2, List.of(order(TEA, 1, 2))),
			new Scenario("산딸기차", TEA.name(), null, null, List.of(), 2, List.of(order(TEA, 1, 2))));

	/** 줄 판단과 비교 항목 판정을 한 문자열로 요약한다. */
	private static String summary(ReceiptComparison result) {
		var lines = result.lines().stream().map(line -> line.matchStatus() + "/" + line.targetKey() + "/"
				+ line.candidateScope() + "/" + line.candidateKeys()).toList();
		var items = result.items().stream().map(item -> item.targetKey() + "/" + item.result() + "/"
				+ item.knownQuantity() + "/" + item.receiptQuantity()).toList();
		return lines + " " + items;
	}

	/** 저장소의 최신 카탈로그 매핑(0001 + 0002)으로 같은 사례를 확인한다. */
	@Nested
	class LatestCatalog {

		private static final Path MAPPING = Path.of("sql", "cafe-menu-data", "mapping");

		@Test
		void customOptionGroupsFrom0002DoNotProduceMisconfirmations() throws IOException {
			var paik = mapped(1102);
			var large = mapped(1103);
			var shotSyrup = mappedOrder(paik, 1, 2, "ICE", "샷 추가", "시럽 추가");
			var largeIce = mappedOrder(large, 2, 2, "ICE");
			var menus = List.of(paik, large);

			var conflict = ReceiptComparator.compare(complete(item("아메리카노 ICE +샷 추가 +2샷 추가 +시럽 추가 2잔",
					paik.name(), "ICE", null, List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, shotSyrup));
			assertUnknown(itemOf(conflict, shotSyrup));

			var foreign = ReceiptComparator.compare(complete(item("빽사이즈 아메리카노 ICE +2샷 추가 2잔", large.name(),
					"ICE", null, List.of(), 2)), mappedInput(menus, largeIce));
			assertUnknown(itemOf(foreign, largeIce));

			var cancelled = ReceiptComparator.compare(complete(item("아메리카노 ICE 2잔 +샷 추가 +시럽 추가 취소",
					paik.name(), "ICE", null, List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, shotSyrup));
			assertUnknown(itemOf(cancelled, shotSyrup));

			var exact = ReceiptComparator.compare(complete(item("아메리카노 ICE +샷 추가 +시럽 추가 2잔", paik.name(),
					"ICE", null, List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, shotSyrup));
			assertConfirmed(itemOf(exact, shotSyrup), 2, Result.MATCH);
		}

		@Test
		void starbucksSplitMenuKeepsCustomOptionRules() throws IOException {
			var hot = mapped(3117);
			var ice = mapped(3118);
			var menus = List.of(hot, ice);
			var custom = mappedOrder(ice, 1, 2, "ICE", "Tall", "샷 추가", "시럽 추가");
			String name = "카페 아메리카노";

			var exact = ReceiptComparator.compare(complete(item(name + " ICE Tall +샷 추가 +시럽 추가 2잔", name, "ICE",
					"Tall", List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, custom));
			assertConfirmed(itemOf(exact, custom), 2, Result.MATCH);

			var cancelled = ReceiptComparator.compare(complete(item(name + " ICE Tall +샷 추가 +시럽 추가 취소 2잔", name,
					"ICE", "Tall", List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, custom));
			assertUnknown(itemOf(cancelled, custom));

			var trailing = ReceiptComparator.compare(complete(item(name + " 디카페인라떼 ICE Tall +샷 추가 +시럽 추가 2잔",
					name, "ICE", "Tall", List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, custom));
			assertUnknown(itemOf(trailing, custom));

			var refund = ReceiptComparator.compare(complete(item(name + " ICE Tall +샷 추가 +시럽 추가 환불 (2잔)", name,
					"ICE", "Tall", List.of("샷 추가", "시럽 추가"), 2)), mappedInput(menus, custom));
			assertUnknown(itemOf(refund, custom));
		}

		@Test
		void labeledCodesNeverActAsTemperatureSizeOrCancellation() throws IOException {
			var latte = mapped(1107);
			var hot = mappedOrder(latte, 1, 2, "HOT");
			var ice = mappedOrder(latte, 2, 2, "ICE");
			var both = new ComparisonInput(latte.cafeId(), List.of(hot, ice), List.of(latte));

			var unprinted = ReceiptComparator.compare(complete(item(latte.name() + " 2잔 | 품목코드 ICE-731",
					latte.name(), "ICE", null, List.of(), 2)), both);
			assertUnknown(itemOf(unprinted, hot));
			assertUnknown(itemOf(unprinted, ice));

			// 앞 단어에 붙은 코드 표시는 걷어 내지 않는다. 걷어 내면 ICE가 새 독립 단어가 된다.
			var joined = ReceiptComparator.compare(complete(item(latte.name() + " 2잔 ICE품목코드 A731",
					latte.name(), "ICE", null, List.of(), 2)), both);
			assertUnknown(itemOf(joined, hot));
			assertUnknown(itemOf(joined, ice));

			for (String code : List.of("A731", "ICE-731", "VOID-731")) {
				var printed = ReceiptComparator.compare(complete(item(latte.name() + " HOT 2잔 | 품목코드 " + code,
						latte.name(), "HOT", null, List.of(), 2)), mappedInput(List.of(latte), hot));
				assertConfirmed(itemOf(printed, hot), 2, Result.MATCH);
			}

			var starbucks = mapped(3118);
			var tall = mappedOrder(starbucks, 3, 2, "ICE", "Tall", "샷 추가", "시럽 추가");
			var grande = mappedOrder(starbucks, 4, 2, "ICE", "Grande", "샷 추가", "시럽 추가");
			var sized = ReceiptComparator.compare(complete(item("카페 아메리카노 (ICE) +샷 추가 +시럽 추가 2잔 | 상품코드 Tall-731",
					starbucks.name(), "ICE", "Tall", List.of("샷 추가", "시럽 추가"), 2)),
					new ComparisonInput(starbucks.cafeId(), List.of(tall, grande), List.of(starbucks)));
			assertUnknown(itemOf(sized, tall));
			assertUnknown(itemOf(sized, grande));
		}

		private CatalogMenu mapped(long menuId) throws IOException {
			String[] menu = rows("menu").stream().filter(row -> Long.parseLong(row[0]) == menuId).findFirst()
				.orElseThrow();
			long cafeId = rows("menu_category").stream().filter(row -> row[0].equals(menu[1]))
				.mapToLong(row -> Long.parseLong(row[1])).findFirst().orElseThrow();
			List<String[]> options = rows("menu_option");
			List<CatalogGroup> groups = rows("menu_option_group").stream()
				.filter(row -> Long.parseLong(row[1]) == menuId)
				.map(group -> new CatalogGroup(Long.parseLong(group[0]), group[4], Integer.parseInt(group[5]),
						Integer.parseInt(group[6]), options.stream().filter(option -> option[1].equals(group[0]))
							.map(option -> new CatalogOption(Long.parseLong(option[0]), option[5], true)).toList()))
				.toList();
			return new CatalogMenu(menuId, cafeId, menu[4], true, groups);
		}

		private List<String[]> rows(String table) throws IOException {
			return Files.readAllLines(MAPPING.resolve(table + ".csv"), StandardCharsets.UTF_8).stream().skip(1)
				.map(line -> line.split(",", -1)).toList();
		}

		private OrderedItem mappedOrder(CatalogMenu menu, long orderItemId, int quantity, String... names) {
			List<OptionLabel> labels = menu.groups().stream()
				.flatMap(group -> group.options().stream().filter(option -> Arrays.asList(names).contains(option.name()))
					.map(option -> new OptionLabel(option.optionId(), group.name(), option.name())))
				.sorted(Comparator.comparingLong(OptionLabel::optionId)).toList();
			assertThat(labels).hasSize(names.length);
			return new OrderedItem(orderItemId,
					OrderCombination.of(menu.menuId(), labels.stream().map(OptionLabel::optionId).toList()), menu.name(),
					labels, quantity);
		}

		private ComparisonInput mappedInput(List<CatalogMenu> menus, OrderedItem order) {
			return new ComparisonInput(menus.getFirst().cafeId(), List.of(order), menus);
		}

	}

	private static CatalogOption opt(long id, String name) {
		return new CatalogOption(id, name, true);
	}

	/** 카탈로그 옵션 ID로 만든 주문 품목. 표시 이름은 카탈로그의 그룹·옵션 이름을 쓴다. */
	private static OrderedItem order(CatalogMenu menu, long orderItemId, int quantity, long... optionIds) {
		List<OptionLabel> labels = menu.groups().stream()
			.flatMap(group -> group.options().stream()
				.filter(option -> Arrays.stream(optionIds).anyMatch(id -> id == option.optionId()))
				.map(option -> new OptionLabel(option.optionId(), group.name(), option.name())))
			.sorted(Comparator.comparingLong(OptionLabel::optionId)).toList();
		assertThat(labels).hasSize(optionIds.length);
		return new OrderedItem(orderItemId,
				OrderCombination.of(menu.menuId(), labels.stream().map(OptionLabel::optionId).toList()), menu.name(),
				labels, quantity);
	}

	private static ComparisonInput input(List<OrderedItem> orders) {
		return new ComparisonInput(CAFE_ID, orders, CATALOG);
	}

	@SafeVarargs
	private static ReceiptComparison compare(List<OrderedItem> orders, Map<String, Object>... rows) {
		return ReceiptComparator.compare(complete(rows), input(orders));
	}

	private static ComparisonItem itemOf(ReceiptComparison result, OrderedItem order) {
		return result.items().stream().filter(item -> item.combination().equals(order.combination())).findFirst()
			.orElseThrow();
	}

	private static void assertLine(ReceiptComparison result, int index, MatchStatus status, CandidateScope scope,
			OrderedItem... candidates) {
		AnalysisLineResult line = result.lines().get(index);
		assertThat(line.matchStatus()).as("line %d status", index + 1).isEqualTo(status);
		assertThat(line.targetKey()).as("line %d target", index + 1).isNull();
		assertThat(line.candidateScope()).as("line %d scope", index + 1).isEqualTo(scope);
		assertThat(line.candidateKeys()).as("line %d candidates", index + 1).containsExactlyInAnyOrderElementsOf(
				Arrays.stream(candidates).map(order -> TargetKey.of(order.combination())).toList());
	}

	private static void assertMatched(ReceiptComparison result, int index, OrderedItem order) {
		AnalysisLineResult line = result.lines().get(index);
		assertThat(line.matchStatus()).as("line %d status", index + 1).isEqualTo(MatchStatus.MATCHED);
		assertThat(line.targetKey()).isEqualTo(TargetKey.of(order.combination()));
	}

	private static void assertUnknown(ComparisonItem item) {
		assertThat(item.result()).as("receipt=%s, lower bound=%s", item.receiptQuantity(), item.knownQuantity())
			.isEqualTo(Result.UNKNOWN);
		assertThat(item.knownQuantity()).isZero();
		assertThat(item.receiptQuantity()).isNull();
	}

	private static void assertConfirmed(ComparisonItem item, long quantity, Result result) {
		assertThat(item.result()).isEqualTo(result);
		assertThat(item.knownQuantity()).isEqualTo(quantity);
		assertThat(item.receiptQuantity()).isEqualTo(quantity);
	}

}
