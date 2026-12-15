package com.miri.backend.receipt.comparison;

import java.util.ArrayList;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;

/** 메가 R11·R18·R19의 상품명/숫자 행을 비교 전용 수량 표기로 바꾼다. 금액으로 옵션이나 수량을 추정하지 않는다. */
final class MegaReceipt {

	private static final Pattern HEADER = Pattern.compile("\\[(?:포장|매장)\\]\\h*\\((ice|hot)\\)\\h*(.+)");
	private static final Pattern OPTION = Pattern.compile("(?:[ᄂ└↳]\\h*▶?|▶)\\h*.+");
	private static final String MONEY = "(?:[1-9][0-9]{0,8}|[1-9][0-9]{0,2}(?:,[0-9]{3}){1,2})";
	private static final Pattern COLUMNS = Pattern.compile(
			"(" + MONEY + ")\\h+([1-9][0-9]{0,2})\\h+(0|" + MONEY + ")\\h+(" + MONEY + ")");
	private static final Pattern COUNT = Pattern.compile("(?:수량\\h*[:=]?\\h*)?([1-9][0-9]{0,2})(?:개|잔)?");

	private MegaReceipt() {
	}

	static boolean hasHeader(String first, String name, @Nullable Temperature temperature) {
		var header = HEADER.matcher(first.strip());
		return temperature != null && header.matches() && temperature.name().equalsIgnoreCase(header.group(1))
				&& ReceiptText.comparable(header.group(2)).equals(ReceiptText.comparable(name));
	}

	/** 첫 수량은 음료, 그 뒤의 수량은 직전 옵션에만 붙인다. 남는 행이 있으면 일부만 채택하지 않는다. */
	static String @Nullable [] quantityRows(String[] rows) {
		if (rows.length < 2) {
			return null;
		}
		String quantity = quantity(rows[1].strip());
		if (quantity == null) {
			return null;
		}
		var result = new ArrayList<String>();
		result.add(rows[0] + " " + quantity);
		for (int i = 2; i < rows.length; i++) {
			String option = rows[i].strip();
			if (!OPTION.matcher(option).matches()) {
				return null;
			}
			// 원문에 금액이 없고 옵션명 옆에 수량이 있으면 기존 옵션명·수량 검증에 그대로 넘긴다.
			if (i + 1 < rows.length && !OPTION.matcher(rows[i + 1].strip()).matches()) {
				String count = quantity(rows[++i].strip());
				if (count == null) {
					return null;
				}
				option += " " + count;
			}
			result.add(option);
		}
		return result.toArray(String[]::new);
	}

	private static @Nullable String quantity(String row) {
		var count = COUNT.matcher(row);
		if (count.matches()) {
			return count.group(1);
		}
		var columns = COLUMNS.matcher(row);
		if (!columns.matches()) {
			return null;
		}
		// 단가·할인·금액은 최대 9자리, 수량은 최대 3자리다. 산술 검증은 long 범위 안이다.
		long price = money(columns.group(1));
		long discount = money(columns.group(3));
		long amount = money(columns.group(4));
		return price * Integer.parseInt(columns.group(2)) - discount == amount ? columns.group(2) : null;
	}

	private static long money(String value) {
		return Long.parseLong(value.replace(",", ""));
	}

}
