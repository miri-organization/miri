package com.miri.backend.receipt.comparison;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.CandidateIndex.OrderedCombination;
import com.miri.backend.receipt.comparison.CandidateIndex.Token;
import com.miri.backend.receipt.comparison.CandidateIndex.Universe;
import com.miri.backend.receipt.comparison.ComparisonItem.Kind;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;

/**
 * 검증된 추출 결과를 모집 카페의 카탈로그·마감 주문과 대조하는 비교기(계약서 §3 매칭과 확인 불가 전파).
 *
 * <p>진입점은 {@link #compare(ExtractionValidationResult.Valid, ComparisonInput)} 하나이며 검증 완료 결과만 받는다. 추출
 * 줄을 다루는 처리는 모두 이 클래스의 private 메서드라 검증되지 않은 DTO로 같은 처리를 실행할 경로가 없다. 매칭과 합산에는
 * {@code usable*} 값과 원문으로 확인한 값만 쓰고, 원본 줄은 결과에 그대로 보존한다. 로그를 남기지 않는다.
 *
 * <h2>줄 매칭</h2>
 * <ol>
 * <li>{@code ITEM}이 아닌 줄과 PARTIAL의 101번 판독 누락 줄은 미연결 {@code ALL}이다.</li>
 * <li>사용 가능한 정규화 이름이 없거나 원문({@code rawText})에 그 이름이 없으면 {@code ALL}이다. 이름이 카페의 어떤 메뉴
 * (현재 이름·주문 시점 이름)와도 같지 않으면 {@code ALL}이다.</li>
 * <li>원문과 일치한 온도·사이즈·옵션 근거로 후보 조합을 거른다. 원문과 상충하거나 줄이 잘려
 * 조합을 배제할 수 없으면 같은 이름의 주문 후보를 남긴다.</li>
 * <li>후보가 하나뿐이고, 옵션 근거가 확인되었고({@code options}가 null이 아니고 원문과 일치), 줄에
 * {@code CROPPED_OR_BLURRED}가 없고, 조합의 옵션이 모두 근거 또는 유일 선택지로 설명되면 {@code MATCHED}다. 주문
 * 조합이 아니면 현재 판매 중인 조합일 때만 연결해 {@code EXTRA}가 된다.</li>
 * <li>그 밖에는 미연결이다. 후보 중 주문 조합이 있으면 {@code SUBSET}, 없으면 {@code NONE}이다. 근거가 모든 후보와
 * 모순되면 이름이 같은 메뉴의 주문 조합으로 넓혀 판단한다.</li>
 * </ol>
 *
 * <h2>수량과 판정</h2>
 * 연결된 줄 중 수량이 원문의 독립된 정수와 같은 줄만 {@code knownQuantity}에 더한다. 수량이 없거나 원문과 맞지 않는
 * 연결 줄, {@code ALL} 줄, 그 조합을 후보로 가진 {@code SUBSET} 줄은 그 주문 조합의 불확실성이다. 미연결 줄의 수량은
 * 어느 조합에도 더하지 않는다.
 */
public final class ReceiptComparator {

	private ReceiptComparator() {
	}

	public static ReceiptComparison compare(ExtractionValidationResult.Valid valid, ComparisonInput input) {
		Objects.requireNonNull(valid, "valid");
		Objects.requireNonNull(input, "input");
		ReceiptExtractionV1 extraction = valid.extraction();
		CandidateIndex index = new CandidateIndex(input);
		List<LineMatch> matches = new ArrayList<>();
		for (int i = 0; i < extraction.lines().size(); i++) {
			matches.add(match(i + 1, extraction.lines().get(i), index));
		}
		if (extraction.coverage() == ReceiptExtractionV1.Coverage.PARTIAL) {
			matches.add(LineMatch.system());
		}
		List<ComparisonItem> items = compareItems(matches, index);
		Map<OrderCombination, TargetKey> keys = new LinkedHashMap<>();
		items.forEach(item -> keys.put(item.combination(), item.targetKey()));
		List<AnalysisLineResult> lines = matches.stream().map(match -> match.toResult(keys)).toList();
		return new ReceiptComparison(extraction.coverage(), lines, items);
	}

	private static LineMatch match(int lineNo, ExtractedLineV1 line, CandidateIndex index) {
		if (line.kind() != ExtractedLineV1.Kind.ITEM) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		String name = line.usableNormalizedMenuName();
		if (name == null || ReceiptText.comparable(name).isEmpty()) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		Set<Long> menuIds = index.menusNamed(ReceiptText.comparable(name));
		String rawName = line.rawItemName();
		// 원문 품목명이 더 긴 실제 메뉴명이라면 그 내부의 짧은 모델 제안보다 강한 근거다.
		if (rawName != null && longerName(rawName, name) && ReceiptText.contains(line.rawText(), rawName)) {
			Set<Long> rawMenuIds = index.menusNamed(ReceiptText.comparable(rawName));
			if (rawMenuIds.isEmpty()) {
				return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
			}
			if (Collections.disjoint(rawMenuIds, menuIds)) {
				name = rawName;
				menuIds = rawMenuIds;
			}
		}
		if (menuIds.isEmpty() || !ReceiptText.contains(line.rawText(), name)
				|| index.hasLongerMenuName(line.rawText(), name, menuIds)) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		if (line.hasIssue(Issue.CROPPED_OR_BLURRED) || line.hasIssue(Issue.TEMPERATURE_UNCLEAR)
				|| line.hasIssue(Issue.SIZE_UNCLEAR)) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		String otherText = ReceiptText.without(line.rawText(), name);
		Set<Token> observed = index.observedVariants(menuIds, otherText, name);
		if (!ReceiptText.hasMenuStart(line.rawText(), name, observed.stream().map(Token::value).toList())) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		List<String> options = line.usableOptions();
		boolean optionsConfirmed = options != null && index.hasOptionEvidence(menuIds, otherText, options);
		List<Token> tokens = tokens(line, optionsConfirmed);
		if (tokens.stream().anyMatch(token -> token.type() != Token.Type.OPTION && !observed.contains(token))
				|| hasConflictingVariants(observed)) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		Universe universe = index.universe(menuIds, tokens);
		if (universe.combinations().isEmpty()) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		if (!universe.overflow() && universe.combinations().size() == 1 && optionsConfirmed) {
			OrderCombination only = universe.combinations().iterator().next();
			if (!index.consistent(only, List.copyOf(observed))) {
				return unresolved(lineNo, line, index.orderedOf(menuIds));
			}
			if (index.covered(only, tokens) && (index.isOrdered(only) || index.sellable(only))) {
				return LineMatch.matched(lineNo, line, only, confirmedQuantity(line, name, observed));
			}
		}
		Set<OrderCombination> candidates = new LinkedHashSet<>(universe.combinations());
		candidates.retainAll(index.orderedOf(menuIds));
		return unresolved(lineNo, line, candidates);
	}

	private static LineMatch unresolved(int lineNo, ExtractedLineV1 line, Set<OrderCombination> orderedCandidates) {
		return orderedCandidates.isEmpty() ? LineMatch.unresolved(lineNo, line, CandidateScope.NONE, Set.of())
				: LineMatch.unresolved(lineNo, line, CandidateScope.SUBSET, orderedCandidates);
	}

	private static boolean longerName(String literal, String proposed) {
		String raw = ReceiptText.comparable(literal);
		String name = ReceiptText.comparable(proposed);
		return raw.length() > name.length() && raw.contains(name);
	}

	private static boolean hasConflictingVariants(Set<Token> observed) {
		return observed.stream().map(Token::type).distinct().count() != observed.size();
	}

	private static List<Token> tokens(ExtractedLineV1 line, boolean optionsConfirmed) {
		List<Token> tokens = new ArrayList<>();
		if (line.usableTemperature() != null) {
			tokens.add(Token.of(Token.Type.TEMPERATURE, line.usableTemperature().name()));
		}
		if (line.usableSize() != null) {
			tokens.add(Token.of(Token.Type.SIZE, line.usableSize()));
		}
		if (optionsConfirmed) {
			line.usableOptions().forEach(option -> tokens.add(Token.of(Token.Type.OPTION, option)));
		}
		return tokens;
	}

	/** 원문에서 확인한 수량. 사용 가능 수량이 없거나 원문에 같은 정수가 없으면 null(미확인)이다. 기본값 1을 쓰지 않는다. */
	private static Integer confirmedQuantity(ExtractedLineV1 line, String menuName, Set<Token> variants) {
		Integer quantity = line.usableQuantity();
		if (quantity == null) {
			return null;
		}
		List<String> excluded = new ArrayList<>();
		excluded.add(menuName);
		variants.forEach(token -> excluded.add(token.value()));
		if (line.options() != null) {
			excluded.addAll(line.options());
		}
		return ReceiptText.containsQuantity(line.rawText(), quantity, excluded) ? quantity : null;
	}

	private static List<ComparisonItem> compareItems(List<LineMatch> matches, CandidateIndex index) {
		boolean anyAll = matches.stream().anyMatch(match -> match.scope == CandidateScope.ALL);
		boolean anyUnresolved = matches.stream().anyMatch(match -> match.status == MatchStatus.UNRESOLVED);
		Map<OrderCombination, Tally> tallies = new LinkedHashMap<>();
		for (LineMatch match : matches) {
			if (match.status == MatchStatus.MATCHED) {
				tallies.computeIfAbsent(match.combination, key -> new Tally()).add(match.confirmedQuantity);
			}
		}
		List<ComparisonItem> items = new ArrayList<>();
		for (OrderedCombination ordered : index.orderedCombinations()) {
			Tally tally = tallies.getOrDefault(ordered.combination(), new Tally());
			boolean candidate = matches.stream()
				.anyMatch(match -> match.scope == CandidateScope.SUBSET && match.candidates.contains(ordered.combination()));
			boolean uncertain = tally.unknown || anyAll || candidate;
			items.add(orderedItem(ordered, tally.known, uncertain));
		}
		List<ComparisonItem> extras = new ArrayList<>();
		tallies.forEach((combination, tally) -> {
			if (!index.isOrdered(combination)) {
				extras.add(extraItem(combination, index, tally, anyUnresolved));
			}
		});
		extras.sort(Comparator.comparing(ComparisonItem::targetKey));
		items.addAll(extras);
		return items;
	}

	/** 계약서 §3 규칙 3. 하한이 주문을 넘으면 불일치, 영향 있는 불확실성이 있으면 확인 불가, 없으면 확정 수량으로 판정. */
	private static ComparisonItem orderedItem(OrderedCombination ordered, long known, boolean uncertain) {
		long orderedQuantity = ordered.quantity();
		Long receipt = uncertain ? null : known;
		Result result;
		if (known > orderedQuantity) {
			result = Result.MISMATCH;
		}
		else if (uncertain) {
			result = Result.UNKNOWN;
		}
		else {
			result = known == orderedQuantity ? Result.MATCH : Result.MISMATCH;
		}
		return new ComparisonItem(ordered.key(), Kind.ORDERED, ordered.combination(), ordered.menuName(),
				ordered.labels(), orderedQuantity, known, receipt, result);
	}

	/**
	 * 계약서 §3 규칙 4. 확인 수량이 1 이상이면 불일치, 없으면 확인 불가. 미연결 줄이 하나라도 있으면 같은 조합일 수 있으므로
	 * 확정 수량을 비운다.
	 */
	private static ComparisonItem extraItem(OrderCombination combination, CandidateIndex index, Tally tally,
			boolean anyUnresolved) {
		boolean uncertain = tally.unknown || anyUnresolved;
		Long receipt = uncertain ? null : tally.known;
		Result result = tally.known >= 1 ? Result.MISMATCH : Result.UNKNOWN;
		return new ComparisonItem(TargetKey.of(combination), Kind.EXTRA, combination,
				index.catalogMenuName(combination), index.catalogLabels(combination), 0, tally.known, receipt, result);
	}

	private static final class Tally {

		private long known;

		private boolean unknown;

		void add(Integer confirmedQuantity) {
			if (confirmedQuantity == null) {
				unknown = true;
			}
			else {
				known = Math.addExact(known, confirmedQuantity);
			}
		}

	}

	/** 줄 하나의 매칭 판단. 결과 레코드로 바꾸기 전의 중간 값이다. */
	private static final class LineMatch {

		private final int lineNo;

		private final ExtractedLineV1 line;

		private final MatchStatus status;

		private final OrderCombination combination;

		private final Integer confirmedQuantity;

		private final CandidateScope scope;

		private final Set<OrderCombination> candidates;

		private LineMatch(int lineNo, ExtractedLineV1 line, MatchStatus status, OrderCombination combination,
				Integer confirmedQuantity, CandidateScope scope, Set<OrderCombination> candidates) {
			this.lineNo = lineNo;
			this.line = line;
			this.status = status;
			this.combination = combination;
			this.confirmedQuantity = confirmedQuantity;
			this.scope = scope;
			this.candidates = Set.copyOf(candidates);
		}

		static LineMatch matched(int lineNo, ExtractedLineV1 line, OrderCombination combination, Integer quantity) {
			return new LineMatch(lineNo, line, MatchStatus.MATCHED, combination, quantity, CandidateScope.NONE,
					Set.of());
		}

		static LineMatch unresolved(int lineNo, ExtractedLineV1 line, CandidateScope scope,
				Set<OrderCombination> candidates) {
			return new LineMatch(lineNo, line, MatchStatus.UNRESOLVED, null, null, scope, candidates);
		}

		static LineMatch system() {
			return new LineMatch(AnalysisLineResult.SYSTEM_LINE_NO, null, MatchStatus.UNRESOLVED, null, null,
					CandidateScope.ALL, Set.of());
		}

		AnalysisLineResult toResult(Map<OrderCombination, TargetKey> keys) {
			Set<TargetKey> candidateKeys = new TreeSet<>();
			candidates.forEach(candidate -> candidateKeys.add(keys.get(candidate)));
			if (line == null) {
				return new AnalysisLineResult(lineNo, ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null, status, null,
						scope, List.of());
			}
			return new AnalysisLineResult(lineNo, line.kind(), Source.MODEL, line, line.usableQuantity(), status,
					combination == null ? null : keys.get(combination), scope, List.copyOf(candidateKeys));
		}

	}

}
