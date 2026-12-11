package com.miri.backend.receipt.comparison;

import static com.miri.backend.receipt.comparison.ComparisonFixtures.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.ComparisonItem.Kind;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

/** 연결 키, 결과 모델의 계약 조건, 입력 모델, 검증 완료 결과만 받는 진입 경계. */
class ComparisonModelTests {

	// ---- targetKey ----

	@Test
	void targetKeyIsSha256OfContractStringInLowercaseHex() {
		// 기대값은 외부 도구(sha256sum)로 계산한 값이다.
		assertThat(TargetKey.of(combination(101L, 10012L)).hex())
			.isEqualTo("098b580da3c1017fae8a442d13f7c7a6c6893dde4ca78612ab85c8068396e01d");
		assertThat(TargetKey.of(combination(5L)).hex())
			.isEqualTo("ec64151619b30f1aad702367b2a23dc78fef228335aa7599c62cb61088f5dfee");
		assertThat(TargetKey.of(new OrderCombination(102L, List.of(10024L, 10022L))).hex())
			.isEqualTo("f1a20a0bea1464df88fca5d03821a5d477719d37145a8f636ee4f71f5be8e086");
	}

	@Test
	void targetKeySourceUsesNumericAscendingOrder() {
		assertThat(TargetKey.source(new OrderCombination(7L, List.of(100L, 20L, 3L)))).isEqualTo("7:3,20,100");
		assertThat(TargetKey.source(combination(7L))).isEqualTo("7:");
		assertThat(TargetKey.of(combination(7L, 100L, 20L))).isEqualTo(TargetKey.of(combination(7L, 20L, 100L)));
		assertThat(TargetKey.of(combination(7L, 20L))).isNotEqualTo(TargetKey.of(combination(72L, 0L)));
	}

	@Test
	void targetKeyBytesRoundTripAndRejectInvalidHex() {
		TargetKey key = TargetKey.of(combination(101L, 10012L));

		assertThat(key.bytes()).hasSize(32);
		assertThat(java.util.HexFormat.of().formatHex(key.bytes())).isEqualTo(key.hex());
		assertThatIllegalArgumentException().isThrownBy(() -> new TargetKey(key.hex().toUpperCase()));
		assertThatIllegalArgumentException().isThrownBy(() -> new TargetKey(key.hex().substring(1)));
	}

	// ---- 비교 항목의 계약 조건 ----

	@Test
	void comparisonItemEnforcesContractChecks() {
		OrderCombination combination = combination(AMERICANO, AMERICANO_ICE);
		TargetKey key = TargetKey.of(combination);
		List<OptionLabel> labels = List.of(new OptionLabel(AMERICANO_ICE, "온도", "ICE"));

		assertThat(new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 2, 2, 2L, Result.MATCH))
			.isNotNull();
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.EXTRA, combination, "아메리카노", labels, 0, 1, 1L, Result.MATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 0, 0, 0L, Result.MATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.EXTRA, combination, "아메리카노", labels, 1, 1, 1L, Result.MISMATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 2, 1, 2L, Result.MISMATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 2, 1, 1L, Result.UNKNOWN));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 2, 2, null, Result.MATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", labels, 2, 1, null, Result.MISMATCH));
		assertThatIllegalArgumentException().isThrownBy(() -> new ComparisonItem(TargetKey.of(combination(1L)),
				Kind.ORDERED, combination, "아메리카노", labels, 2, 2, 2L, Result.MATCH));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ComparisonItem(key, Kind.ORDERED, combination, "아메리카노", List.of(), 2, 2, 2L, Result.MATCH));
	}

	@Test
	void lineResultEnforcesContractChecks() {
		assertThatIllegalArgumentException().isThrownBy(() -> new AnalysisLineResult(101,
				ExtractedLineV1.Kind.ITEM, Source.SYSTEM, null, null, MatchStatus.UNRESOLVED, null, CandidateScope.ALL,
				List.of()));
		assertThatIllegalArgumentException().isThrownBy(() -> new AnalysisLineResult(100,
				ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null, MatchStatus.UNRESOLVED, null,
				CandidateScope.ALL, List.of()));
		TargetKey key = TargetKey.of(combination(1L));
		assertThatIllegalArgumentException().isThrownBy(() -> new AnalysisLineResult(101,
				ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null, MatchStatus.UNRESOLVED, null,
				CandidateScope.SUBSET, List.of()));
		assertThatIllegalArgumentException().isThrownBy(() -> new AnalysisLineResult(101,
				ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null, MatchStatus.UNRESOLVED, key,
				CandidateScope.ALL, List.of()));
		assertThatIllegalArgumentException().isThrownBy(() -> new AnalysisLineResult(101,
				ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null, MatchStatus.UNRESOLVED, null,
				CandidateScope.ALL, List.of(key)));
		assertThat(new AnalysisLineResult(101, ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null,
				MatchStatus.UNRESOLVED, null, CandidateScope.ALL, List.of())).isNotNull();
	}

	@Test
	void comparisonRejectsCandidateKeysThatAreNotOrderedCombinations() {
		Valid valid = complete(item("자몽에이드 2", "자몽에이드", null, null, List.of(), 2));
		ReceiptComparison comparison = ReceiptComparator.compare(valid, input(americanoIce(1, 1)));
		ComparisonItem extra = comparison.items().get(1);
		AnalysisLineResult forged = new AnalysisLineResult(1, ExtractedLineV1.Kind.ITEM, Source.MODEL,
				comparison.lines().get(0).extracted(), 2, MatchStatus.UNRESOLVED, null, CandidateScope.SUBSET,
				List.of(extra.targetKey()));

		assertThatIllegalArgumentException().isThrownBy(
				() -> new ReceiptComparison(comparison.coverage(), List.of(forged), comparison.items()));
		assertThatIllegalArgumentException().isThrownBy(
				() -> new ReceiptComparison(ReceiptExtractionV1.Coverage.UNREADABLE, List.of(), List.of()));
	}

	// ---- 입력 모델 ----

	@Test
	void orderedItemNormalizesCombinationAndRejectsInconsistentSnapshots() {
		OrderedItem item = new OrderedItem(1, new OrderCombination(LATTE, List.of(LATTE_TALL, LATTE_ICE)), "카페 라떼",
				List.of(new OptionLabel(LATTE_ICE, "온도", "ICE"), new OptionLabel(LATTE_TALL, "사이즈", "Tall")), 1);

		assertThat(item.combination().optionIds()).containsExactly(LATTE_ICE, LATTE_TALL);
		assertThatIllegalArgumentException().isThrownBy(() -> new OrderedItem(1, combination(LATTE, LATTE_ICE),
				"카페 라떼", List.of(new OptionLabel(LATTE_ICE, "온도", "ICE")), 0));
		assertThatIllegalArgumentException().isThrownBy(() -> new OrderedItem(1, combination(LATTE, LATTE_ICE),
				"카페 라떼", List.of(new OptionLabel(LATTE_TALL, "사이즈", "Tall")), 1));
		assertThatIllegalArgumentException().isThrownBy(() -> new ComparisonInput(CAFE,
				List.of(americanoIce(1, 1), americanoIce(1, 2)), catalog()));
	}

	// ---- 진입 경계 ----

	@Test
	void comparatorOnlyAcceptsValidatedResults() throws Exception {
		List<Method> exposed = Arrays.stream(ReceiptComparator.class.getDeclaredMethods())
			.filter(method -> !Modifier.isPrivate(method.getModifiers()))
			.toList();

		// Task 8-5b: 최초 비교는 검증 완료 결과만 받는다. 재비교(recompare)는 성공 때 검증을 통과해 저장된 줄과 서비스가
		// 형식 검사한 담당자 수정만 받으며, 모델 줄에는 최초 비교와 같은 private 매칭을 적용한다.
		assertThat(exposed).extracting(Method::getName).containsExactlyInAnyOrder("compare", "recompare");
		assertThat(exposed).filteredOn(method -> method.getName().equals("compare")).singleElement()
			.satisfies(method -> assertThat(method.getParameterTypes()).containsExactly(Valid.class, ComparisonInput.class));
		assertThat(exposed).filteredOn(method -> method.getName().equals("recompare")).singleElement()
			.satisfies(method -> assertThat(method.getParameterTypes()).containsExactly(
					com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage.class, List.class,
					ComparisonInput.class));
		assertThat(ReceiptComparator.class.getDeclaredConstructors())
			.allSatisfy(constructor -> assertThat(Modifier.isPrivate(constructor.getModifiers())).isTrue());
	}

	@Test
	void noOtherComparisonTypeRunsMatchingOnUnverifiedDtos() {
		for (Class<?> type : List.of(CandidateIndex.class, ReceiptText.class, ComparisonInput.class, OrderedItem.class,
				CatalogMenu.class, TargetKey.class, ComparisonItem.class, ReceiptComparison.class)) {
			for (Method method : type.getDeclaredMethods()) {
				assertThat(method.getParameterTypes()).as(type.getSimpleName() + "." + method.getName())
					.doesNotContain(ExtractedLineV1.class, ReceiptExtractionV1.class);
			}
		}
		assertThat(Arrays.stream(AnalysisLineResult.class.getDeclaredMethods())
			.filter(method -> Arrays.asList(method.getParameterTypes()).contains(ExtractedLineV1.class))).isEmpty();
	}

	@Test
	void resultPreservesOriginalLineAndCannotBeModified() {
		Valid valid = complete(item("ICE 아메리카노 1 +샷", "아메리카노", "ICE", null, List.of("샷"), 1,
				"OPTION_ATTACHMENT_UNCLEAR"));

		ReceiptComparison comparison = ReceiptComparator.compare(valid, input(americanoIce(1, 1)));

		assertThat(comparison.lines().get(0).extracted()).isSameAs(valid.extraction().lines().get(0));
		assertThat(comparison.lines().get(0).extracted().options()).containsExactly("샷");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> comparison.lines().add(comparison.lines().get(0)))
			.isInstanceOf(UnsupportedOperationException.class);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> comparison.items().clear())
			.isInstanceOf(UnsupportedOperationException.class);
	}

}
