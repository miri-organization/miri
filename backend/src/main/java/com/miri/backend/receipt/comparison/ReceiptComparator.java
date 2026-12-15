package com.miri.backend.receipt.comparison;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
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
 * <li>후보 조합을 만들기 전에 원문 근거(온도·사이즈 표기, 인쇄된 이 카페의 옵션)를 모은다. 다음 검증은 후보 개수와
 * 관계없이 적용한다.
 * <ul>
 * <li>원문은 보존하고, 표시된 품목코드를 걷어 낸 근거 표현 하나로 모든 판정을 한다.</li>
 * <li>품목명·원문 근거와 수량·가격·취소 표시를 걷어 내도 글자가 남으면(더 긴 미등록 품목명 등) {@code ALL}이다. 남은
 * 글자가 원문의 명시적인 {@code +} 추가 표기 안에만 있으면 미등록 추가 옵션이라 확정하지 않고 같은 메뉴의 후보로
 * 남긴다. 모델 보고값은 V1 검증을 통과하고 불확실 이슈가 없어도 원문을 지우지 못한다.</li>
 * <li>인쇄된 옵션을 모델이 모두 보고하지 않았으면 모델의 옵션 보고로 후보를 좁히지 않는다.</li>
 * </ul></li>
 * <li>원문과 일치한 온도·사이즈·옵션 근거로 후보 조합을 거른다. 원문과 상충하거나 줄이 잘려
 * 조합을 배제할 수 없으면 같은 이름의 주문 후보를 남긴다.</li>
 * <li>후보가 하나뿐이고, 옵션 근거가 확인되었고({@code options}가 null이 아니고 원문과 일치), 줄에
 * {@code CROPPED_OR_BLURRED}가 없고, 조합의 옵션이 모두 근거 또는 유일 선택지로 설명되면 {@code MATCHED}다. 주문
 * 조합이 아니면 현재 판매 중인 조합일 때만 연결해 {@code EXTRA}가 된다. 다만 줄에 취소·삭제·반품·환불 표시가 있거나
 * 원문 근거(다른 메뉴의 옵션, 같은 단일 선택 그룹의 다른 옵션 포함)가 그 조합에 없으면 같은 메뉴의 후보로 남긴다.
 * 표시가 붙은 옵션은 구매 근거가 아니다.</li>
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
			matches.add(match(i + 1, extraction.lines().get(i), index, input.layout(),
					extraction.coverage() == ReceiptExtractionV1.Coverage.COMPLETE));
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

	/**
	 * 담당자 수정 후 최신본(CURRENT)을 다시 만든다(Task 8-5b, 계약서 §4). 같은 마감 주문·카탈로그 입력과 {@link #compare}의
	 * 집계 규칙을 그대로 쓴다. {@code MODEL} 줄은 최초 비교와 같은 결과를 재현하고, {@code HOST} 줄은 담당자 값과 결정을 따른다.
	 *
	 * @throws InvalidLineEditException 담당자가 고른 조합이 주문 조합도, 현재 판매 중인 조합도 아니다
	 */
	public static ReceiptComparison recompare(ReceiptExtractionV1.Coverage coverage, List<LineEdit> lines,
			ComparisonInput input) {
		Objects.requireNonNull(coverage, "coverage");
		Objects.requireNonNull(input, "input");
		CandidateIndex index = new CandidateIndex(input);
		List<LineMatch> matches = new ArrayList<>();
		lines.stream().sorted(Comparator.comparingInt(LineEdit::lineNo))
			.forEach(line -> matches.add(rematch(line, index, input.layout(),
					coverage == ReceiptExtractionV1.Coverage.COMPLETE)));
		List<ComparisonItem> items = compareItems(matches, index);
		Map<OrderCombination, TargetKey> keys = new LinkedHashMap<>();
		items.forEach(item -> keys.put(item.combination(), item.targetKey()));
		List<AnalysisLineResult> results = matches.stream().map(match -> match.toResult(keys)).toList();
		return new ReceiptComparison(coverage, results, items);
	}

	private static LineMatch rematch(LineEdit edit, CandidateIndex index, ReceiptLayout layout, boolean complete) {
		int lineNo = edit.lineNo();
		if (edit.source() == Source.SYSTEM) {
			if (lineNo != AnalysisLineResult.SYSTEM_LINE_NO) {
				throw new IllegalArgumentException("The system line has a fixed number");
			}
			return LineMatch.system();
		}
		ExtractedLineV1 values = edit.values();
		if (edit.source() == Source.MODEL) {
			return match(lineNo, values, index, layout, complete);
		}
		Integer quantity = edit.quantity();
		return switch (edit.decision()) {
			case LineEdit.Decision.Auto auto -> hostMatch(lineNo, values, quantity, index);
			case LineEdit.Decision.Select select -> {
				OrderCombination combination = OrderCombination.of(select.combination().menuId(),
						select.combination().optionIds());
				if (!index.isOrdered(combination) && !index.sellable(combination)) {
					throw new InvalidLineEditException(lineNo);
				}
				yield LineMatch.host(lineNo, values, quantity, MatchStatus.MATCHED, combination, CandidateScope.NONE,
						Set.of());
			}
			case LineEdit.Decision.Unresolved unresolved -> hostUnresolved(lineNo, values, quantity,
					hostMenus(values, index), index);
			case LineEdit.Decision.Exclude exclude -> LineMatch.host(lineNo, values, quantity, MatchStatus.EXCLUDED,
					null, CandidateScope.NONE, Set.of());
			case LineEdit.Decision.Keep keep -> kept(lineNo, values, quantity, keep, index);
		};
	}

	/**
	 * 담당자 값으로 매칭한다. 담당자는 이미지를 보고 값을 정정했으므로 원문 근거 대신 그 값을 근거로 쓴다. 다만 조합 확정 조건
	 * (후보 하나, 옵션 확인, 옵션 근거 또는 유일 선택지, 주문 조합 또는 판매 중)은 최초 비교와 같다.
	 */
	private static LineMatch hostMatch(int lineNo, ExtractedLineV1 values, Integer quantity, CandidateIndex index) {
		Set<Long> menuIds = hostMenus(values, index);
		if (menuIds.isEmpty() || values.options() == null) {
			return hostUnresolved(lineNo, values, quantity, menuIds, index);
		}
		List<Token> tokens = new ArrayList<>();
		if (values.temperature() != null) {
			tokens.add(Token.of(Token.Type.TEMPERATURE, values.temperature().name()));
		}
		if (values.size() != null) {
			tokens.add(Token.of(Token.Type.SIZE, values.size()));
		}
		values.options().forEach(option -> tokens.add(Token.of(Token.Type.OPTION, option)));
		Universe universe = index.universe(menuIds, tokens);
		if (!universe.overflow() && universe.combinations().size() == 1) {
			OrderCombination only = universe.combinations().iterator().next();
			if (index.covered(only, tokens) && (index.isOrdered(only) || index.sellable(only))) {
				return LineMatch.host(lineNo, values, quantity, MatchStatus.MATCHED, only, CandidateScope.NONE,
						Set.of());
			}
		}
		Set<OrderCombination> candidates = new LinkedHashSet<>(universe.combinations());
		candidates.retainAll(index.orderedOf(menuIds));
		if (candidates.isEmpty()) {
			candidates = index.orderedOf(menuIds);
		}
		return LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null,
				candidates.isEmpty() ? CandidateScope.NONE : CandidateScope.SUBSET, candidates);
	}

	/** 메뉴명이 카페 메뉴를 가리키면 그 메뉴의 주문 조합만, 가리키지 못하면 모든 주문 조합이 후보다. */
	private static LineMatch hostUnresolved(int lineNo, ExtractedLineV1 values, Integer quantity, Set<Long> menuIds,
			CandidateIndex index) {
		if (menuIds.isEmpty()) {
			return LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null, CandidateScope.ALL, Set.of());
		}
		Set<OrderCombination> candidates = index.orderedOf(menuIds);
		return LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null,
				candidates.isEmpty() ? CandidateScope.NONE : CandidateScope.SUBSET, candidates);
	}

	private static Set<Long> hostMenus(ExtractedLineV1 values, CandidateIndex index) {
		String name = values.normalizedMenuName();
		if (name == null || ReceiptText.comparable(name).isEmpty()) {
			return Set.of();
		}
		return index.menusNamed(ReceiptText.comparable(name));
	}

	/** 저장된 담당자 판단. 입력이 바뀌어 더는 성립하지 않는 연결·후보는 보수적으로 모든 주문 조합의 불확실성으로 돌린다. */
	private static LineMatch kept(int lineNo, ExtractedLineV1 values, Integer quantity, LineEdit.Decision.Keep keep,
			CandidateIndex index) {
		return switch (keep.status()) {
			case MATCHED -> {
				OrderCombination target = keep.target();
				if (target != null && (index.isOrdered(target) || index.sellable(target))) {
					yield LineMatch.host(lineNo, values, quantity, MatchStatus.MATCHED, target, CandidateScope.NONE,
							Set.of());
				}
				yield LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null, CandidateScope.ALL, Set.of());
			}
			case EXCLUDED -> LineMatch.host(lineNo, values, quantity, MatchStatus.EXCLUDED, null, CandidateScope.NONE,
					Set.of());
			case UNRESOLVED -> {
				Set<OrderCombination> candidates = new LinkedHashSet<>(keep.candidates());
				candidates.removeIf(candidate -> !index.isOrdered(candidate));
				if (keep.scope() == CandidateScope.SUBSET && candidates.isEmpty()) {
					yield LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null, CandidateScope.ALL,
							Set.of());
				}
				yield LineMatch.host(lineNo, values, quantity, MatchStatus.UNRESOLVED, null, keep.scope(),
						keep.scope() == CandidateScope.SUBSET ? candidates : Set.of());
			}
		};
	}

	private static LineMatch match(int lineNo, ExtractedLineV1 line, CandidateIndex index,
			ReceiptLayout layout, boolean complete) {
		if (line.kind() != ExtractedLineV1.Kind.ITEM) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		String name = line.usableNormalizedMenuName();
		if (name == null || ReceiptText.comparable(name).isEmpty()) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		Set<Long> menuIds = index.menusNamed(ReceiptText.comparable(name));
		// 원문은 보존하고, 모든 판정은 표시된 품목코드를 걷어 낸 같은 근거 표현으로 한다.
		String source = ReceiptText.evidence(line.rawText());
		String rawName = line.rawItemName();
		// 원문 품목명이 더 긴 실제 메뉴명이라면 그 내부의 짧은 모델 제안보다 강한 근거다.
		if (rawName != null && longerName(rawName, name) && ReceiptText.contains(source, rawName)) {
			Set<Long> rawMenuIds = index.menusNamed(ReceiptText.comparable(rawName));
			if (rawMenuIds.isEmpty() && !layout.explains(rawName, name)) {
				return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
			}
			if (!rawMenuIds.isEmpty() && Collections.disjoint(rawMenuIds, menuIds)) {
				name = rawName;
				menuIds = rawMenuIds;
			}
		}
		ReceiptLayout.Item item = layout.read(source, name, line.usableTemperature(), line.usableOptions(), index);
		if (item == null || index.hasLongerMenuName(source, name, menuIds)) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		String text = item.text();
		// 메뉴명을 품은 옵션명(유자차 시럽) 안의 메뉴명은 품목 출현이 아니다. 세지도, 걷어 내지도 않는다.
		List<String> enclosingOptions = index.optionNamesContaining(name);
		int occurrences = ReceiptText.occurrences(text, name, enclosingOptions);
		if (menuIds.isEmpty() || occurrences == 0 || index.hasLongerMenuName(text, name, menuIds)) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		// 원문 근거는 후보 조합을 만들기 전에 한 번 모은다. 아래 검증은 후보가 몇 개가 되든 같게 적용된다.
		String otherText = ReceiptText.without(text, name, enclosingOptions);
		Set<Token> observed = index.observedVariants(menuIds, otherText, name);
		if (!ReceiptText.hasMenuStart(text, name, observed.stream().map(Token::value).toList())) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		List<Token> printedOptions = index.printedOptions(otherText);
		List<Token> evidence = new ArrayList<>(observed);
		evidence.addAll(printedOptions);
		// 원문·카탈로그로 확인한 표기만 걷어 낸다. 모델 보고값은 불확실 이슈 여부와 관계없이 남은 글자를 지우지 못하고,
		// 원문의 명시적인 + 추가 표기만 미등록 추가 옵션의 근거가 된다. 추가 표기는 줄을 넘지 않고, 그 안에 다른 메뉴명이
		// 있으면 여러 품목이 한 줄에 섞인 것이므로 품목별 근거를 나누지 않는다.
		ReceiptText.Residue residue = ReceiptText.residue(otherText, values(evidence), index.otherMenuNames(menuIds));
		if (residue == ReceiptText.Residue.UNKNOWN) {
			return LineMatch.unresolved(lineNo, line, CandidateScope.ALL, Set.of());
		}
		boolean unknownAddOn = residue == ReceiptText.Residue.ADD_ON;
		// 같은 메뉴가 한 추출 항목에 여러 번 인쇄되면 원문 근거(온도·사이즈·옵션)가 어느 출현의 것인지 나눌 수 없다.
		// 한 출현의 근거로 다른 출현의 조합을 배제하지 않도록 후보를 좁히기 전에 그 메뉴의 주문 조합을 모두 남긴다.
		if (occurrences > 1 || line.hasIssue(Issue.CROPPED_OR_BLURRED) || line.hasIssue(Issue.TEMPERATURE_UNCLEAR)
				|| line.hasIssue(Issue.SIZE_UNCLEAR)) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		List<String> options = item.options();
		// +옵션 연속 표기와 별도 옵션 줄이 모두 모인 비교용 원문에서 출현 위치를 센다.
		if (layout != ReceiptLayout.LEGACY && repeatedOption(otherText, printedOptions, options)) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		// 원문에 인쇄된 옵션을 모델이 빠뜨렸으면 모델의 옵션 보고로 후보를 좁히지 않는다(배제도 확정도 하지 않는다).
		boolean optionsConfirmed = options != null && index.hasOptionEvidence(menuIds, otherText, options)
				&& reportsEvery(options, printedOptions);
		List<Token> tokens = tokens(line, optionsConfirmed ? options : null);
		if (tokens.stream().anyMatch(token -> token.type() != Token.Type.OPTION && !observed.contains(token))
				|| hasConflictingVariants(observed)) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		Universe universe = index.universe(menuIds, tokens);
		if (complete && item.printedSelection() && optionsConfirmed && line.issues().isEmpty() && !unknownAddOn
				&& line.usableQuantity() != null && !ReceiptText.hasNegation(source)) {
			universe = index.printedSelection(menuIds, tokens, universe, layout);
		}
		if (universe.combinations().isEmpty()) {
			return unresolved(lineNo, line, index.orderedOf(menuIds));
		}
		// 취소·환불 표시가 있으면 줄 전체인지 일부 옵션인지 정하지 않고, 미등록 추가 표기가 있으면 조합을 모르므로
		// 같은 메뉴의 후보로만 남긴다.
		if (!universe.overflow() && universe.combinations().size() == 1 && optionsConfirmed && !unknownAddOn
				&& !ReceiptText.hasNegation(otherText)) {
			OrderCombination only = universe.combinations().iterator().next();
			// 원문의 변형·옵션(다른 메뉴의 옵션 포함)이 하나라도 이 조합에 없으면 확정하지 않는다.
			if (!index.consistent(only, evidence)) {
				return unresolved(lineNo, line, index.orderedOf(menuIds));
			}
			if (index.covered(only, tokens) && (index.isOrdered(only) || index.sellable(only))) {
				List<Token> verified = new ArrayList<>(evidence);
				verified.addAll(tokens);
				List<String> checkedOptions = layout == ReceiptLayout.LEGACY ? List.of() : values(printedOptions);
				Integer quantity = confirmedQuantity(line, item.quantityText(), name, verified, checkedOptions);
				// 옵션은 한 잔마다 동일하게 적용된다. 같은 주문이 여러 줄에 나뉠 수 있어 줄별로 검증한 뒤 합산한다.
				if (!checkedOptions.isEmpty()
						&& (quantity == null || item.optionCounts().stream().anyMatch(count -> !count.equals(quantity)))) {
					return unresolved(lineNo, line, index.orderedOf(menuIds));
				}
				return LineMatch.matched(lineNo, line, only, quantity);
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

	private static boolean repeatedOption(String text, List<Token> printed, List<String> reported) {
		if (reported != null && reported.stream().map(ReceiptText::comparable).distinct().count() != reported.size()) {
			return true;
		}
		List<String> names = values(printed);
		for (String name : names) {
			List<String> longer = names.stream().filter(other -> other.length() > name.length() && other.contains(name)).toList();
			if (ReceiptText.occurrences(text, name, longer) > 1) {
				return true;
			}
		}
		return false;
	}

	/** 원문에 독립적으로 인쇄된 카페 옵션을 모델이 모두 보고했다. */
	private static boolean reportsEvery(List<String> reported, List<Token> printedOptions) {
		Set<String> names = new HashSet<>();
		reported.forEach(option -> names.add(ReceiptText.comparable(option)));
		return printedOptions.stream().allMatch(token -> names.contains(token.value()));
	}

	private static List<String> values(List<Token> tokens) {
		return tokens.stream().map(Token::value).toList();
	}

	private static boolean hasConflictingVariants(Set<Token> observed) {
		return observed.stream().map(Token::type).distinct().count() != observed.size();
	}

	private static List<Token> tokens(ExtractedLineV1 line, List<String> options) {
		List<Token> tokens = new ArrayList<>();
		if (line.usableTemperature() != null) {
			tokens.add(Token.of(Token.Type.TEMPERATURE, line.usableTemperature().name()));
		}
		if (line.usableSize() != null) {
			tokens.add(Token.of(Token.Type.SIZE, line.usableSize()));
		}
		if (options != null) {
			options.forEach(option -> tokens.add(Token.of(Token.Type.OPTION, option)));
		}
		return tokens;
	}

	/**
	 * 근거 표현에서 확인한 수량. 사용 가능 수량이 없거나 같은 정수가 없으면 null(미확인)이다. 기본값 1을 쓰지 않는다.
	 * 메뉴명과 확인된 변형·옵션 표기만 걷어 내고 판독하며, 모델이 보고한 표기로 원문을 지우지 않는다. 메뉴명이 여러 번
	 * 인쇄된 줄은 이 단계에 오기 전에 후보로 남는다.
	 */
	private static Integer confirmedQuantity(ExtractedLineV1 line, String text, String menuName, List<Token> verified,
			List<String> checkedOptions) {
		Integer quantity = line.usableQuantity();
		if (quantity == null) {
			return null;
		}
		List<String> excluded = new ArrayList<>();
		excluded.add(menuName);
		excluded.addAll(values(verified));
		return ReceiptText.containsQuantity(text, quantity, excluded, checkedOptions) ? quantity : null;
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

		private final Source source;

		private final Integer quantity;

		private final MatchStatus status;

		private final OrderCombination combination;

		private final Integer confirmedQuantity;

		private final CandidateScope scope;

		private final Set<OrderCombination> candidates;

		private LineMatch(int lineNo, ExtractedLineV1 line, Source source, Integer quantity, MatchStatus status,
				OrderCombination combination, Integer confirmedQuantity, CandidateScope scope,
				Set<OrderCombination> candidates) {
			this.lineNo = lineNo;
			this.line = line;
			this.source = source;
			this.quantity = quantity;
			this.status = status;
			this.combination = combination;
			this.confirmedQuantity = confirmedQuantity;
			this.scope = scope;
			this.candidates = Set.copyOf(candidates);
		}

		static LineMatch matched(int lineNo, ExtractedLineV1 line, OrderCombination combination, Integer quantity) {
			return new LineMatch(lineNo, line, Source.MODEL, line.usableQuantity(), MatchStatus.MATCHED, combination,
					quantity, CandidateScope.NONE, Set.of());
		}

		static LineMatch unresolved(int lineNo, ExtractedLineV1 line, CandidateScope scope,
				Set<OrderCombination> candidates) {
			return new LineMatch(lineNo, line, Source.MODEL, line.usableQuantity(), MatchStatus.UNRESOLVED, null, null,
					scope, candidates);
		}

		/** 담당자 줄. 담당자 수량은 원문 대조 없이 확인된 수량이다. */
		static LineMatch host(int lineNo, ExtractedLineV1 values, Integer quantity, MatchStatus status,
				OrderCombination combination, CandidateScope scope, Set<OrderCombination> candidates) {
			return new LineMatch(lineNo, values, Source.HOST, quantity, status, combination,
					status == MatchStatus.MATCHED ? quantity : null, scope, candidates);
		}

		static LineMatch system() {
			return new LineMatch(AnalysisLineResult.SYSTEM_LINE_NO, null, Source.SYSTEM, null, MatchStatus.UNRESOLVED,
					null, null, CandidateScope.ALL, Set.of());
		}

		AnalysisLineResult toResult(Map<OrderCombination, TargetKey> keys) {
			Set<TargetKey> candidateKeys = new TreeSet<>();
			candidates.forEach(candidate -> candidateKeys.add(keys.get(candidate)));
			if (line == null) {
				return new AnalysisLineResult(lineNo, ExtractedLineV1.Kind.UNREADABLE_REGION, Source.SYSTEM, null, null,
						status, null, scope, List.of());
			}
			return new AnalysisLineResult(lineNo, line.kind(), source, line, quantity, status,
					combination == null ? null : keys.get(combination), scope, List.copyOf(candidateKeys));
		}

	}

	/** 담당자가 고른 조합이 주문 조합도, 현재 판매 중인 조합도 아니다. */
	public static final class InvalidLineEditException extends IllegalArgumentException {

		private final int lineNo;

		InvalidLineEditException(int lineNo) {
			super("Line " + lineNo + " selects a combination that is neither ordered nor sellable");
			this.lineNo = lineNo;
		}

		public int lineNo() {
			return lineNo;
		}

	}

}
