package com.miri.backend.receipt.comparison;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.miri.backend.receipt.analysis.ReceiptExtractionV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.ComparisonItem.Kind;

/**
 * 한 분석의 매칭·비교 결과. Task 8-5가 {@code INITIAL}과 {@code CURRENT} 슬롯에 같은 내용으로 저장한다. 줄은 줄 번호 순,
 * 비교 항목은 주문 조합 우선 후 연결 키 순이다(계약서 §4).
 *
 * <p>줄의 연결 키는 같은 결과의 비교 항목을, {@code SUBSET}의 후보 키는 같은 결과의 주문 조합만 가리켜야 한다(계약서 §1의
 * 복합 FK와 후보 소속 조건).
 */
public record ReceiptComparison(ReceiptExtractionV1.Coverage coverage, List<AnalysisLineResult> lines,
		List<ComparisonItem> items) {

	public ReceiptComparison {
		Objects.requireNonNull(coverage, "coverage");
		lines = List.copyOf(lines);
		items = List.copyOf(items);
		if (coverage == ReceiptExtractionV1.Coverage.UNREADABLE) {
			throw new IllegalArgumentException("Unreadable extractions have no comparison");
		}
		Map<TargetKey, ComparisonItem> byKey = items.stream()
			.collect(Collectors.toMap(ComparisonItem::targetKey, Function.identity()));
		Set<Integer> lineNos = new HashSet<>();
		for (AnalysisLineResult line : lines) {
			if (!lineNos.add(line.lineNo())) {
				throw new IllegalArgumentException("Duplicate line number");
			}
			if (line.matchStatus() == MatchStatus.MATCHED && !byKey.containsKey(line.targetKey())) {
				throw new IllegalArgumentException("A matched line must refer to a comparison item");
			}
			if (line.candidateKeys().stream()
				.anyMatch(key -> !byKey.containsKey(key) || byKey.get(key).kind() != Kind.ORDERED)) {
				throw new IllegalArgumentException("Candidate keys must be ordered combinations");
			}
		}
		if (lineNos.contains(AnalysisLineResult.SYSTEM_LINE_NO) != (coverage == ReceiptExtractionV1.Coverage.PARTIAL)) {
			throw new IllegalArgumentException("Only partial comparisons contain the required system line");
		}
	}

}
