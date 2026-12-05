package com.miri.backend.receipt.comparison;

import java.text.Normalizer;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 원문 표기의 경계와 NFKC를 적용한다. 유사도나 지점별 인쇄 규칙은 쓰지 않는다. */
final class ReceiptText {

	private static final String WORD = "[\\p{L}\\p{N}]";

	private static final Pattern NUMBER = Pattern.compile(
			"(?<![\\p{L}\\p{N}.,])[1-9][0-9]{0,2}(?![\\p{N}]|[.,][0-9])");

	private static final Pattern QUANTITY_UNIT = Pattern.compile("(?U)^\\s*(?:개|잔|컵|pcs?)(?![\\p{L}\\p{N}])");

	private static final Pattern QUANTITY_PREFIX = Pattern.compile("(?U)(?:수량\\s*[:=]?|×)\\s*$");

	private static final Pattern NON_QUANTITY_PREFIX = Pattern.compile(
			"(?U)(?:[+\\-−±₩$€]|단가|금액|할인|합계|소계|가격|품목\\s*코드|상품\\s*코드|코드|반품|환불|취소|조정)\\s*[:=#]?\\s*$");

	private static final Pattern NON_QUANTITY_SUFFIX = Pattern.compile("(?U)^\\s*(?:원|₩|krw\\b|%|달러)");

	private static final Pattern BARE_QUANTITY = Pattern.compile("(?U)^[\\s()\\[\\]|:]*([1-9][0-9]{0,2})[\\s()\\[\\]|:]*$");

	private ReceiptText() {
	}

	static String comparable(String value) {
		return normalized(value).replaceAll("(?U)\\s+", "");
	}

	private static String normalized(String value) {
		return Normalizer.normalize(value, Normalizer.Form.NFKC)
			.replaceAll("\\p{Cf}", "").toLowerCase(Locale.ROOT);
	}

	/** 문자열이 다른 단어의 일부일 때는 근거로 쓰지 않는다. 내부 띄어쓰기 차이는 허용한다. */
	static boolean contains(String raw, String value) {
		return !comparable(value).isEmpty() && token(value).matcher(normalized(raw)).find();
	}

	/** 더 긴 미등록 품목명의 뒷부분을 메뉴명으로 확정하지 않는다. 확인된 앞쪽 변형 표기만 제거한다. */
	static boolean hasMenuStart(String raw, String menuName, List<String> variants) {
		String text = normalized(raw);
		Matcher name = token(menuName).matcher(text);
		while (name.find()) {
			String prefix = text.substring(0, name.start());
			for (String variant : variants) {
				prefix = without(prefix, variant);
			}
			if (prefix.matches("(?U)[\\s()\\[\\]|:*]*")) {
				return true;
			}
		}
		return false;
	}

	/** 원문에 있는 다른 옵션 표기의 일부인 경우만 제외한다. */
	static boolean containsOutside(String raw, String value, List<String> overlapping) {
		String text = normalized(raw);
		List<Matcher> enclosing = overlapping.stream().map(other -> token(other).matcher(text)).toList();
		Matcher evidence = token(value).matcher(text);
		while (evidence.find()) {
			boolean embedded = enclosing.stream().anyMatch(other -> {
				other.reset();
				while (other.find()) {
					if (other.start() <= evidence.start() && other.end() >= evidence.end()) {
						return true;
					}
				}
				return false;
			});
			if (!embedded) {
				return true;
			}
		}
		return false;
	}

	static String without(String raw, String value) {
		return token(value).matcher(normalized(raw)).replaceAll(" ");
	}

	private static Pattern token(String value) {
		String joined = comparable(value).codePoints()
			.mapToObj(cp -> Pattern.quote(Character.toString(cp)))
			.collect(Collectors.joining("\\s*"));
		return Pattern.compile("(?U)(?<!" + WORD + ")" + joined + "(?!" + WORD + ")");
	}

	/**
	 * 수량 단위나 표시가 있으면 그 수량을 확인한다. 표시가 없어도 품목·옵션을 걷어 낸 나머지가 정수 하나뿐이면
	 * 기존의 간단한 품목-수량 서식을 지원한다. 가격·코드·부호와 붙은 숫자나 여러 수량은 사용하지 않는다.
	 */
	static boolean containsQuantity(String raw, int quantity, List<String> excluded) {
		String text = normalized(raw).replaceAll("(?<![\\p{L}\\p{N}])x(?=[0-9])", "×");
		List<String> parts = excluded.stream()
			.filter(part -> part != null && !comparable(part).isEmpty())
			.sorted(Comparator.comparingInt((String part) -> comparable(part).length()).reversed())
			.toList();
		for (String part : parts) {
			text = Pattern.compile("\\+?" + token(part).pattern()).matcher(text).replaceAll(" ");
		}
		Set<Integer> tagged = new HashSet<>();
		Matcher numbers = NUMBER.matcher(text);
		while (numbers.find()) {
			String before = text.substring(0, numbers.start());
			String after = text.substring(numbers.end());
			if (!NON_QUANTITY_PREFIX.matcher(before).find() && !NON_QUANTITY_SUFFIX.matcher(after).find()
					&& (QUANTITY_UNIT.matcher(after).find() || QUANTITY_PREFIX.matcher(before).find())) {
				tagged.add(Integer.parseInt(numbers.group()));
			}
		}
		if (!tagged.isEmpty()) {
			return tagged.equals(Set.of(quantity));
		}
		Matcher bare = BARE_QUANTITY.matcher(text);
		return bare.matches() && Integer.parseInt(bare.group(1)) == quantity;
	}

}
