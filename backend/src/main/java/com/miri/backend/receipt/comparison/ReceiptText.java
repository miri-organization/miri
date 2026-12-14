package com.miri.backend.receipt.comparison;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * 원문 표기의 경계와 NFKC를 적용한다. 인쇄 양식은 ReceiptLayout에서 별도로 처리한다.
 *
 * <p>비교기는 원문({@code rawText})을 바꾸지 않고 {@link #evidence(String)}로 근거 추출용 표현을 한 번 만든다. 이후
 * 메뉴·온도·사이즈·옵션·수량·취소 판정은 모두 그 표현을 쓴다. 표현에서 걷어 낸 자리는 {@link #GAP}으로 채워, 떨어져
 * 있던 글자가 붙어 새 근거가 생기지 않게 한다.
 *
 * <p>원문 경계와 문맥은 다음처럼 보존한다.
 * <ul>
 * <li>걷어 내는 영역은 시작과 끝이 원문에서 이미 단어 경계인 것만 고른다. 단어에 붙은 표시({@code ICE품목코드})를
 * 걷어 내면 앞뒤가 새 독립 단어가 되므로 걷어 내지 않는다.</li>
 * <li>줄바꿈은 경계다. 품목명 내부 띄어쓰기 허용과 {@code +} 추가 표기는 줄을 넘지 않는다. LF와 CRLF는 같게 읽는다.</li>
 * <li>숫자 앞의 공백·괄호·배수 표시·부호는 하나의 수량 문맥으로 읽는다. 문맥 안에 부호나 지원하지 않는 기호가 있으면
 * 수량을 확정하지 않는다.</li>
 * </ul>
 */
final class ReceiptText {

	/** 걷어 낸 자리. 이름 비교가 넘는 공백이 아니고 글자도 아니다. */
	private static final String GAP = " | ";

	private static final String WORD = "[\\p{L}\\p{N}]";

	private static final Pattern NUMBER = Pattern.compile(
			"(?<![\\p{L}\\p{N}.,])[1-9][0-9]{0,2}(?![\\p{N}]|[.,][0-9])");

	// 검증 단계에서 버릴 숫자도 먼저 한 덩어리로 찾는다. 단가 1,000원 등의 문맥은 그 뒤에 판별한다.
	private static final Pattern NUMERIC_RUN = Pattern.compile("\\p{N}+(?:[.,]\\p{N}+)*+");

	private static final Pattern DRINK_UNIT = Pattern.compile("(?U)^\\s*(?:잔|컵)(?![\\p{L}\\p{N}])");

	private static final Pattern QUANTITY_MARK = Pattern.compile("수량|×|x|개|잔|컵|pcs?");

	private static final Pattern QUANTITY_UNIT = Pattern.compile("(?U)^\\s*(?:개|잔|컵|pcs?)(?![\\p{L}\\p{N}])");

	private static final Pattern QUANTITY_PREFIX = Pattern.compile("(?U)(?:수량\\s*[:=]?|×)\\s*$");

	/**
	 * 숫자 바로 앞의 수량 문맥. 직전 단어와 숫자 사이의 글자·숫자가 아닌 기호 전체와 독립된 배수 표시 {@code x}를 묶는다.
	 * 부호와 숫자 사이에 공백·배수 표시가 끼어도({@code − x 2잔}) 부호는 이 문맥 안에 남는다.
	 */
	private static final Pattern QUANTITY_CONTEXT = Pattern.compile(
			"(?U)(?:[^\\p{L}\\p{N}]|(?<![\\p{L}\\p{N}])x(?![\\p{L}\\p{N}]))*$");

	/** 양수 수량 문맥으로 읽는 기호. 공백·괄호·콜론·구분 표시·배수 표시만 둔다. 부호와 그 밖의 기호는 수량을 불명확하게 한다. */
	private static final Pattern PLAIN_CONTEXT = Pattern.compile("(?U)[\\s()\\[\\]{}:=#|×x]*");

	/** 수량이 아닌 숫자 앞의 단어. 괄호·대괄호·콜론으로 감싼 수량({@code 환불 (2잔)}, {@code 반품: [2잔]})도 묶는다. */
	private static final Pattern NON_QUANTITY_WORD = Pattern.compile(
			"(?U)(?:단가|금액|할인|합계|소계|가격|코드|반품|환불|취소|조정)$");

	private static final Pattern NON_QUANTITY_SUFFIX = Pattern.compile("(?U)^\\s*(?:원|₩|krw\\b|%|달러)");

	private static final Pattern BARE_QUANTITY = Pattern.compile("(?U)^[\\s()\\[\\]|:]*([1-9][0-9]{0,2})[\\s()\\[\\]|:]*$");

	/** 구매가 아니거나 구매를 되돌리는 표시. 한글은 붙여 쓴 표기({@code 시럽추가취소})도 찾는다. */
	private static final String NEGATION = "(?:취소|삭제|반품|환불|(?<!\\p{L})(?:void|cancel(?:l?ed)?|refund(?:ed)?)(?!\\p{L}))";

	private static final Pattern ANY_NEGATION = Pattern.compile("(?U)" + NEGATION);

	/** 독립 단어인 취소·환불 표시. 단어에 붙은 표시는 걷어 내지 않아 앞 글자가 새 독립 단어가 되지 않는다. */
	private static final Pattern STANDALONE_NEGATION = Pattern.compile(
			"(?U)(?<!" + WORD + ")" + NEGATION + "(?!" + WORD + ")");

	private static final Pattern NEGATION_AFTER = Pattern.compile("(?U)^[\\s()\\[\\]{}:]*" + NEGATION);

	/** {@code 취소 시럽 추가}처럼 바로 앞에 붙은 표시. {@code +}로 시작하는 다음 옵션({@code 취소 +샷 추가})에는 걸지 않는다. */
	private static final Pattern NEGATION_BEFORE = Pattern.compile("(?U)" + NEGATION + "[\\s()\\[\\]{}:]*$");

	/**
	 * 품목·변형·옵션 외에 품목 줄에 남아도 다른 품목명이 아닌 단어. 기존 수량 판독이 이미 구분하는 수량 단위·수량 표시와
	 * 가격·코드 표시만 둔다. 조정·취소·환불 같은 표시는 넣지 않는다.
	 */
	private static final Set<String> ANNOTATION_WORDS = Set.of("개", "잔", "컵", "pc", "pcs", "x", "수량", "원", "krw",
			"달러", "단가", "금액", "할인", "합계", "소계", "가격", "품목", "상품", "코드", "품목코드", "상품코드");

	private static final Pattern LETTERS = Pattern.compile("(?U)\\p{L}+");

	/**
	 * {@code 품목코드}·{@code 상품코드}·{@code 코드} 표시 바로 뒤의 영숫자 코드 하나({@code 품목코드 A731},
	 * {@code 상품코드: B-12}). 숫자를 포함한 영숫자만 코드로 보며, 표시 없이 나온 영문자는 코드가 아니다. 코드는 어떤 구매
	 * 근거도 아니다. 표시는 독립 단어로 시작해야 하고({@code ICE품목코드}의 내부 표시는 코드가 아니다), 표시와 코드는 같은
	 * 줄에 있어야 한다.
	 */
	private static final Pattern CODE_REGION = Pattern.compile("(?U)(?<!" + WORD + ")(?:(?:품목|상품)\\h*)?코드[\\h:=#]*"
			+ "(?=[a-z\\-]*[0-9])[a-z0-9][a-z0-9\\-]*(?!" + WORD + ")");

	/** 줄바꿈 문자. NFKC와 소문자 변환은 줄바꿈을 바꾸지 않는다. */
	private static final String LINE_BREAKS = "\\n\\r\\u000B\\u000C\\u0085\\u2028\\u2029";

	/**
	 * {@code +}로 시작해 다음 {@code +}, 숫자, 걷어 낸 자리, 줄바꿈 전까지인 추가 표기({@code +코코넛밀크 변경}). 다음 줄의
	 * 품목명이나 수량은 앞 품목의 추가 표기가 아니다.
	 */
	private static final Pattern ADD_ON = Pattern.compile("(?U)\\+[^+0-9|" + LINE_BREAKS + "]*");

	private ReceiptText() {
	}

	/** 원문을 근거 추출용 표현으로 바꾼다. NFKC·소문자로 맞추고, 표시된 품목코드 영역을 걷어 낸다. */
	static String evidence(String raw) {
		return CODE_REGION.matcher(normalized(raw)).replaceAll(GAP);
	}

	static String comparable(String value) {
		return normalized(value).replaceAll("(?U)\\s+", "");
	}

	static String normalized(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFKC)
			.replaceAll("\\p{Cf}", "").toLowerCase(Locale.ROOT);
	}

	/** 문자열이 다른 단어의 일부일 때는 근거로 쓰지 않는다. 내부 띄어쓰기 차이는 허용한다. */
	static boolean contains(String text, String value) {
		return !comparable(value).isEmpty() && token(value).matcher(normalized(text)).find();
	}

	/** 더 긴 미등록 품목명의 뒷부분을 메뉴명으로 확정하지 않는다. 확인된 앞쪽 변형 표기만 제거한다. */
	static boolean hasMenuStart(String text, String menuName, List<String> variants) {
		String normalized = normalized(text);
		Matcher name = token(menuName).matcher(normalized);
		while (name.find()) {
			String prefix = normalized.substring(0, name.start());
			for (String variant : variants) {
				prefix = without(prefix, variant);
			}
			if (prefix.matches("(?U)[\\s()\\[\\]|:*]*")) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 구매 근거가 되는 독립 표기가 있다. 원문에 있는 다른 옵션 표기의 일부인 표기와, 바로 앞뒤에 취소·삭제·반품·환불
	 * 표시가 붙은 표기({@code +시럽 추가 취소})는 근거가 아니다.
	 */
	static boolean containsOutside(String text, String value, List<String> overlapping) {
		String normalized = normalized(text);
		for (MatchResult evidence : standalone(normalized, value, overlapping)) {
			boolean negated = NEGATION_AFTER.matcher(normalized.substring(evidence.end())).find()
					|| NEGATION_BEFORE.matcher(normalized.substring(0, evidence.start())).find();
			if (!negated) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 표기의 원문 출현 횟수. 같은 표기가 여러 위치에 있으면 위치마다 센다. 더 긴 표기({@code overlapping}, 예: 메뉴명을
	 * 품은 옵션명 {@code 유자차 시럽}) 안에 있는 출현은 그 표기의 일부이므로 세지 않는다.
	 */
	static int occurrences(String text, String value, List<String> overlapping) {
		return standalone(normalized(text), value, overlapping).size();
	}

	/** {@link #occurrences}에서 센 출현만 걷어 낸다. 더 긴 표기 안의 같은 글자는 남겨 그 표기의 근거를 훼손하지 않는다. */
	static String without(String text, String value, List<String> overlapping) {
		String normalized = normalized(text);
		StringBuilder rest = new StringBuilder();
		int last = 0;
		for (MatchResult match : standalone(normalized, value, overlapping)) {
			rest.append(normalized, last, match.start()).append(GAP);
			last = match.end();
		}
		return rest.append(normalized.substring(last)).toString();
	}

	/** 독립 표기로 나온 위치 중 더 긴 표기 안에 들어 있지 않은 것. */
	private static List<MatchResult> standalone(String normalized, String value, List<String> overlapping) {
		if (comparable(value).isEmpty()) {
			return List.of();
		}
		List<MatchResult> enclosing = overlapping.stream()
			.flatMap(other -> token(other).matcher(normalized).results()).toList();
		return token(value).matcher(normalized).results()
			.filter(match -> enclosing.stream()
				.noneMatch(other -> other.start() <= match.start() && other.end() >= match.end()))
			.toList();
	}

	/** 줄 어디엔가 취소·삭제·반품·환불 표시가 있다. 그 표시가 줄 전체에 걸리는지 일부 옵션에만 걸리는지는 원문만으로 정하지 않는다. */
	static boolean hasNegation(String text) {
		return ANY_NEGATION.matcher(normalized(text)).find();
	}

	/**
	 * 원문과 카탈로그로 확인한 표기({@code explained})를 걷어 낸 나머지를 분류한다.
	 *
	 * <ul>
	 * <li>수량·가격·코드 표시와 취소·환불 표시 외의 글자가 미등록 추가 표기 밖에 남으면 {@link Residue#UNKNOWN}(더 긴
	 * 미등록 품목명 등)이다.</li>
	 * <li>원문의 명시적인 추가 옵션 표기({@code +}로 시작해 같은 줄 안에서 끝나는 표기) 안에만 남으면
	 * {@link Residue#ADD_ON}이다. 다만 그 안에 다른 메뉴명({@code otherItems})이 있으면 다른 품목이 섞인 것이므로
	 * {@link Residue#UNKNOWN}이다.</li>
	 * </ul>
	 * 추가 표기는 조합을 정하지 못하는 미등록 옵션으로만 분류되며 아무것도 확정하거나 좁히지 않는다. 모델 보고값은 V1 검증을
	 * 통과했고 불확실 이슈가 없어도 원문 근거가 아니므로, 남은 글자를 지우거나 추가 옵션으로 분류하는 데 쓰지 않는다.
	 */
	static Residue residue(String text, List<String> explained, List<String> otherItems) {
		String rest = STANDALONE_NEGATION.matcher(normalized(text)).replaceAll(GAP);
		for (String part : longestFirst(explained)) {
			rest = token(part).matcher(rest).replaceAll(GAP);
		}
		if (hasUnannotatedWord(ADD_ON.matcher(rest).replaceAll(GAP))) {
			return Residue.UNKNOWN;
		}
		if (!hasUnannotatedWord(rest)) {
			return Residue.NONE;
		}
		String addOns = rest;
		return otherItems.stream().anyMatch(item -> contains(addOns, item)) ? Residue.UNKNOWN : Residue.ADD_ON;
	}

	private static boolean hasUnannotatedWord(String text) {
		Matcher words = LETTERS.matcher(text);
		while (words.find()) {
			if (!ANNOTATION_WORDS.contains(words.group())) {
				return true;
			}
		}
		return false;
	}

	static String without(String text, String value) {
		return token(value).matcher(normalized(text)).replaceAll(GAP);
	}

	private static List<String> longestFirst(List<String> parts) {
		return parts.stream().filter(part -> part != null && !comparable(part).isEmpty())
			.sorted(Comparator.comparingInt((String part) -> comparable(part).length()).reversed()).toList();
	}

	/** 표기 내부의 띄어쓰기 차이는 허용하되 줄바꿈은 넘지 않는다. */
	static Pattern token(String value) {
		String joined = comparable(value).codePoints()
			.mapToObj(cp -> Pattern.quote(Character.toString(cp)))
			.collect(Collectors.joining("\\h*"));
		return Pattern.compile("(?U)(?<!" + WORD + ")" + joined + "(?!" + WORD + ")");
	}

	/**
	 * 수량 단위나 표시가 있으면 그 수량을 확인한다. 표시가 없어도 품목·옵션을 걷어 낸 나머지가 정수 하나뿐이면
	 * 기존의 간단한 품목-수량 서식을 지원한다. 가격·코드 표시와 붙은 숫자나 여러 수량은 사용하지 않는다.
	 *
	 * <p>수량 표식이 붙은 숫자는 모두 수량 후보다. 표식은 뒤의 수량 단위, 앞 문맥 안의 배수 표시({@code ×}, 독립된
	 * {@code x}), 바로 앞의 {@code 수량} 라벨이다. 후보의 앞 수량 문맥({@link #QUANTITY_CONTEXT})에 부호나 지원하지 않는
	 * 기호가 있으면({@code −×2}, {@code ×−1}, {@code 수량: -1}) 음수이거나 읽지 못한 수량이므로, 다른 숫자가 있어도
	 * 수량을 확정하지 않는다. 세 표식은 같은 검사를 거친다.
	 *
	 * <p>수량은 원문 위치마다 따로 센다. 서로 다른 위치에 수량이 둘 이상 있으면 값이 같아도({@code 1잔 | 1잔}) 한 품목의
	 * 수량인지 여러 품목의 수량인지 알 수 없으므로 확정하지 않는다. 합산하지도 않는다.
	 */
	static boolean containsQuantity(String text, int quantity, List<String> excluded) {
		return containsQuantity(text, quantity, excluded, List.of());
	}

	static boolean containsQuantity(String text, int quantity, List<String> excluded, List<String> checkedOptions) {
		String rest = evidence(text).replaceAll("(?<![\\p{L}\\p{N}])x(?=[0-9])", "×");
		boolean checkOptions = !checkedOptions.isEmpty();
		int firstOption = rest.length();
		for (String part : longestFirst(excluded)) {
			Matcher label = Pattern.compile("\\+?" + token(part).pattern()).matcher(rest);
			if (checkOptions && checkedOptions.contains(part) && label.find()) {
				firstOption = Math.min(firstOption, label.start());
			}
			// 옵션보다 앞인지 뒤인지 판별할 수 있도록 비교용 문자열의 위치를 유지한다.
			rest = checkOptions ? label.replaceAll(m -> "|".repeat(m.end() - m.start())) : label.replaceAll(GAP);
		}
		List<Integer> tagged = new ArrayList<>();
		int possibleCounts = 0;
		Matcher numbers = (checkOptions ? NUMERIC_RUN : NUMBER).matcher(rest);
		while (numbers.find()) {
			String before = rest.substring(0, numbers.start());
			String after = rest.substring(numbers.end());
			Matcher context = QUANTITY_CONTEXT.matcher(before);
			context.find();
			String symbols = context.group();
			String head = before.substring(0, context.start());
			// 수량 표식(단위, 문맥 안의 배수 표시, 바로 앞의 수량 라벨)이 하나라도 있으면 그 숫자는 부호 검사 대상이다.
			// 양수 수량으로 읽는 표시(단위, × 직후, 수량 라벨 직후)는 기존 그대로다.
			boolean marked = QUANTITY_UNIT.matcher(after).find() || QUANTITY_PREFIX.matcher(before).find();
			boolean multiplied = symbols.indexOf('×') >= 0 || symbols.indexOf('x') >= 0;
			boolean labeled = head.endsWith("수량");
			if (NON_QUANTITY_SUFFIX.matcher(after).find() || NON_QUANTITY_WORD.matcher(head).find()) {
				continue;
			}
			if (checkOptions) {
				// 수량 후보가 하나이고 그 전체가 기존 양수 문법에 맞아야 한다. 숫자 일부만 채택하지 않는다.
				if (++possibleCounts > 1 || !NUMBER.matcher(rest).useTransparentBounds(true)
						.region(numbers.start(), numbers.end()).matches()) {
					return false;
				}
				// 옵션 뒤 '수량: 2개'는 음료 수량이 아니다. 단위 없는 단일 정수는 기존 BARE_QUANTITY로만 검증한다.
				if (marked && numbers.start() > firstOption && !DRINK_UNIT.matcher(after).find()) {
					return false;
				}
				// 하나의 수량에 속하지 않은 '수량: ?', '×' 같은 미완성 표기도 무시하지 않는다.
				if (QUANTITY_MARK.matcher(QUANTITY_PREFIX.matcher(before).replaceFirst("")).find()
						|| QUANTITY_MARK.matcher(QUANTITY_UNIT.matcher(after).replaceFirst("")).find()) {
					return false;
				}
			}
			if (!(marked || multiplied || labeled)) {
				continue;
			}
			if (!PLAIN_CONTEXT.matcher(symbols).matches()) {
				return false;
			}
			if (marked) {
				tagged.add(Integer.parseInt(numbers.group()));
			}
		}
		if (!tagged.isEmpty()) {
			return tagged.equals(List.of(quantity));
		}
		Matcher bare = BARE_QUANTITY.matcher(rest);
		return bare.matches() && Integer.parseInt(bare.group(1)) == quantity;
	}

	/** 근거로 설명되지 않고 남은 글자의 종류. */
	enum Residue {

		NONE,

		ADD_ON,

		UNKNOWN

	}

}
