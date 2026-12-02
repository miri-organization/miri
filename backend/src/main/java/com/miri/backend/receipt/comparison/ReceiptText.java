package com.miri.backend.receipt.comparison;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 매칭용 최소 문자열 처리. 유사도, 별칭, 지점별 인쇄 규칙은 쓰지 않는다.
 *
 * <p>비교 형태는 NFKC 정규화(전각 문자·호환 문자 통일), 공백·서식 문자 제거, 로캘 무관 소문자 변환이다. 영수증과
 * 카탈로그의 띄어쓰기 차이({@code 헤이즐넛아메리카노}와 {@code 헤이즐넛 아메리카노})와 대소문자 차이만 흡수한다.
 */
final class ReceiptText {

	/** 소수점·자릿수 쉼표에 붙지 않은 정수. {@code 4,500}은 4500 하나로, {@code 1.5}는 정수로 보지 않는다. */
	private static final Pattern INTEGER = Pattern.compile("(?<![0-9.,])[0-9]+(?:,[0-9]{3})*(?![0-9]|[.,][0-9])");

	private ReceiptText() {
	}

	static String comparable(String value) {
		String normalized = Normalizer.normalize(value, Normalizer.Form.NFKC);
		StringBuilder builder = new StringBuilder(normalized.length());
		normalized.codePoints()
			.filter(cp -> !Character.isWhitespace(cp) && !Character.isSpaceChar(cp)
					&& Character.getType(cp) != Character.FORMAT)
			.forEach(builder::appendCodePoint);
		return builder.toString().toLowerCase(Locale.ROOT);
	}

	/** 원문이 값을 비교 형태로 포함하는지. 비교 형태가 비면 근거로 보지 않는다. */
	static boolean contains(String raw, String value) {
		String needle = comparable(value);
		return !needle.isEmpty() && comparable(raw).contains(needle);
	}

	/**
	 * 원문에 수량과 같은 독립된 정수 표기가 있는지. 품목명·옵션 문자열 안의 숫자({@code 2샷})가 수량의 근거가 되지 않도록
	 * 해당 부분을 지운 뒤 찾는다. 가격({@code 4,500})은 한 정수로 읽혀 수량과 섞이지 않는다.
	 */
	static boolean containsQuantity(String raw, int quantity, Iterable<String> excluded) {
		String text = Normalizer.normalize(raw, Normalizer.Form.NFKC);
		for (String part : excluded) {
			if (part != null && !part.isEmpty()) {
				text = text.replace(Normalizer.normalize(part, Normalizer.Form.NFKC), " ");
			}
		}
		Matcher matcher = INTEGER.matcher(text);
		while (matcher.find()) {
			String digits = matcher.group().replace(",", "");
			if (digits.length() <= 9 && Integer.parseInt(digits) == quantity) {
				return true;
			}
		}
		return false;
	}

}
