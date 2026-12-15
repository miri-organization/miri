package com.miri.backend.receipt.comparison;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;

/** 접수 때 고정한 규칙만 사용한다. 이전 분석의 재비교에는 새 인쇄 규칙을 적용하지 않는다. */
public enum ReceiptLayout {
	LEGACY, COMMON, PAIK, STARBUCKS, MEGA;

	public static ReceiptLayout forAnalysis(String matcher, String prompt) {
		if (!"matcher-v3".equals(matcher) && !"matcher-v4".equals(matcher)) {
			return LEGACY;
		}
		return switch (prompt) {
			case "receipt-v4-mega" -> "matcher-v4".equals(matcher) ? MEGA : COMMON;
			case "receipt-v4-paik" -> PAIK;
			case "receipt-v4-starbucks" -> STARBUCKS;
			default -> COMMON;
		};
	}

	// NFKC가 호환 자모 ㄴ을 ᄂ으로 바꾼다. 옵션 표지는 줄 시작에서만 인정한다.
	private static final Pattern PREFIX = Pattern.compile("^\\h*(?:[ᄂ└↳]\\h*[▶▷►]?|[▶▷►])\\h*");
	private static final Pattern COUNT = Pattern.compile("(?:수량\\h*[:=]?\\h*)?([1-9][0-9]{0,2})(?:개|잔)?");
	private static final Pattern MODE = Pattern.compile("^\\h*\\[(?:포장|매장)\\]");
	private static final String TEMPERATURE = "\\(\\h*(?:ice|iced|hot)\\h*\\)";
	private static final Pattern PAIK_ITEM = Pattern.compile("아메리카노\\h*\\(\\h*ice\\h*\\)\\h+[1-9][0-9]{0,2}");

	boolean explains(String literal, String name) {
		if (this == LEGACY) {
			return false;
		}
		String text = MODE.matcher(ReceiptText.normalized(literal)).replaceFirst("").strip();
		return ReceiptText.comparable(text.replaceFirst("^" + TEMPERATURE, "").replaceFirst(TEMPERATURE + "$", ""))
			.equals(ReceiptText.comparable(name));
	}

	/** 비교용 표현만 바꾼다. 원문과 모델 옵션은 ExtractedLineV1에 남는다. */
	record Item(String text, String quantityText, @Nullable List<String> options, boolean printedSelection,
			List<Integer> optionCounts) {
	}

	@Nullable Item read(String source, String name, @Nullable Temperature temperature, @Nullable List<String> reported,
			CandidateIndex index) {
		if (this == LEGACY) {
			return new Item(source, source, reported, false, List.of());
		}
		String[] rows = source.split("\\R");
		if (rows.length == 0) {
			return null;
		}
		boolean mega = this == MEGA && MegaReceipt.hasHeader(rows[0], name, temperature);
		if (mega) {
			rows = MegaReceipt.quantityRows(rows);
			if (rows == null) {
				return null;
			}
		}
		if (!MODE.matcher(ReceiptText.normalized(name)).find()) {
			rows[0] = MODE.matcher(rows[0]).replaceFirst(" | ");
		}
		// 품목명 바로 뒤의 독립된 온도만 바꾼다. 옵션명과 다른 단어 안의 iced는 그대로 둔다.
		Pattern iced = Pattern.compile("(" + ReceiptText.token(name).pattern()
				+ ")(?:\\h*\\(\\h*iced\\h*\\)|\\h+iced)(?=\\h|$)");
		rows[0] = iced.matcher(rows[0]).replaceFirst("$1(ice)");

		List<String> options = reported == null ? null : new ArrayList<>(reported.stream()
			.map(option -> PREFIX.matcher(ReceiptText.normalized(option)).replaceFirst("").strip()).toList());
		List<String> item = new ArrayList<>();
		List<String> additions = new ArrayList<>();
		List<Integer> optionCounts = new ArrayList<>();
		boolean defaultPrint = false;
		for (int i = 0; i < rows.length; i++) {
			String row = rows[i].strip();
			if (row.isEmpty()) {
				continue;
			}
			var prefix = PREFIX.matcher(row);
			boolean marked = prefix.find();
			String body = marked ? row.substring(prefix.end()) : row;
			if (marked && !item.isEmpty() && !defaultPrint && options != null
					&& isDefaultPrint(body, temperature, options, index)) {
				defaultPrint = true;
				continue;
			}
			// R10의 빽다방 키오스크 표기. 원문과 보고값이 둘 다 일치할 때만 1샷으로 읽는다.
			if (this == PAIK && marked && options != null && !index.hasLabel("에스프레소 1샷 추가")
					&& body.matches("에스프레소\\h+1샷\\h+추가\\h+[1-9][0-9]{0,2}")) {
				int shot = options.indexOf("에스프레소 1샷 추가");
				if (shot >= 0) {
					options.set(shot, "샷 추가");
					body = body.replaceFirst("에스프레소\\h+1샷", "샷");
				}
			}
			boolean continuation = !marked && body.startsWith("+") && !item.isEmpty();
			if (continuation) {
				body = body.substring(1).stripLeading();
			}
			String option = item.isEmpty() ? null : index.optionAtStart(body);
			if (option == null) {
				if (marked || !additions.isEmpty() || defaultPrint) {
					return null;
				}
				item.add(row);
				continue;
			}
			String tail = ReceiptText.token(option).matcher(body).replaceFirst("").strip();
			// 기존 +옵션 나열은 한 품목의 연속 표기다. 맨 뒤의 명시적인 '잔'은 음료 수량이다.
			// 숫자만 있거나 '개'가 붙은 경우, ㄴ·└ 등으로 시작한 별도 옵션 줄에는 적용하지 않는다.
			if (continuation && additions.isEmpty() && !defaultPrint
					&& (tail.isEmpty() || tail.matches("[1-9][0-9]{0,2}잔"))) {
				item.add(row);
				continue;
			}
			// 독립 옵션 줄의 수량은 음료 수량에 합치지 않고, 같은 조합이 모든 잔에 적용되는지 대조한다.
			var count = COUNT.matcher(tail);
			if (!count.matches()) {
				return null;
			}
			optionCounts.add(Integer.parseInt(count.group(1)));
			additions.add(option);
		}
		String quantityText = String.join("\n", item);
		String text = quantityText + (additions.isEmpty() ? "" : "\n" + String.join("\n", additions));
		boolean paik = this == PAIK && defaultPrint && PAIK_ITEM.matcher(quantityText).matches();
		// R18·R19의 기본과 R11의 별도 샷 줄만 미표기 선택지 제외에 사용한다.
		boolean megaCoffee = mega && temperature == Temperature.ICE && name.equals("아메리카노")
				&& item.size() == 1 && (additions.isEmpty() || additions.equals(List.of("샷추가")));
		boolean printedSelection = (paik || megaCoffee) && options != null && options.size() == additions.size()
				&& options.stream().map(ReceiptText::comparable).toList().equals(additions);
		return new Item(text, quantityText, options, printedSelection, List.copyOf(optionCounts));
	}

	private boolean isDefaultPrint(String body, @Nullable Temperature temperature, List<String> options, CandidateIndex index) {
		String label = switch (this) {
			case PAIK -> temperature == Temperature.ICE ? "각얼음" : null;
			case STARBUCKS -> index.hasLabel("리유저블컵") ? null : "리유저블컵(레드)";
			default -> null;
		};
		if (label == null || index.hasLabel(label) || !body.matches(Pattern.quote(label) + "\\h+1")) {
			return false;
		}
		return options.remove(label);
	}
}
