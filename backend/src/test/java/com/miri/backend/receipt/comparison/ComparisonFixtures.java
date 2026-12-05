package com.miri.backend.receipt.comparison;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.miri.backend.receipt.analysis.ReceiptExtractionValidator;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;

import tools.jackson.databind.json.JsonMapper;

/**
 * 비교 테스트 입력. 카탈로그는 카페·메뉴 정책 5.1과 실데이터 형태(온도·사이즈 필수 단일 그룹, 온도별로 나눈 메뉴)를
 * 따르고, 개발용 샘플의 선택 그룹 사례를 더했다. 검증 완료 결과는 실제 검증기로만 만든다.
 */
final class ComparisonFixtures {

	static final long CAFE = 1L;

	static final long OTHER_CAFE = 2L;

	// 아메리카노(101): 온도 HOT·ICE
	static final long AMERICANO = 101L;

	static final long AMERICANO_HOT = 10011L;

	static final long AMERICANO_ICE = 10012L;

	// 카페 라떼(102): 온도 HOT·ICE, 사이즈 Tall·Grande
	static final long LATTE = 102L;

	static final long LATTE_HOT = 10021L;

	static final long LATTE_ICE = 10022L;

	static final long LATTE_TALL = 10023L;

	static final long LATTE_GRANDE = 10024L;

	// 아이스티(103): 온도 ICE 하나
	static final long ICED_TEA = 103L;

	static final long ICED_TEA_ICE = 10031L;

	// 카페 아메리카노 (HOT)(104) / (ICE)(105): 온도별로 나눈 메뉴
	static final long SPLIT_HOT = 104L;

	static final long SPLIT_HOT_HOT = 10041L;

	static final long SPLIT_HOT_TALL = 10042L;

	static final long SPLIT_HOT_GRANDE = 10043L;

	static final long SPLIT_ICE = 105L;

	static final long SPLIT_ICE_ICE = 10051L;

	static final long SPLIT_ICE_TALL = 10052L;

	static final long SPLIT_ICE_GRANDE = 10053L;

	// 자몽에이드(107): 주문되지 않는 메뉴, 온도 ICE 하나
	static final long ADE = 107L;

	static final long ADE_ICE = 10071L;

	// 카페 모카(108): 온도 HOT·ICE, 선택 그룹 토핑(휘핑)
	static final long MOCHA = 108L;

	static final long MOCHA_HOT = 10081L;

	static final long MOCHA_ICE = 10082L;

	static final long MOCHA_WHIP = 10083L;

	// 같은 이름의 딸기라떼 두 메뉴(109, 110)
	static final long STRAWBERRY_A = 109L;

	static final long STRAWBERRY_A_ICE = 10091L;

	static final long STRAWBERRY_B = 110L;

	static final long STRAWBERRY_B_ICE = 10101L;

	// 판매 중단된 시즌 라떼(111)
	static final long SEASON = 111L;

	static final long SEASON_ICE = 10111L;

	// 주문 뒤 이름이 바뀐 말차 라떼(112): 주문 당시 "말차라떼"/"ICE", 현재 "말차 라떼 리뉴얼"/"아이스"
	static final long MATCHA = 112L;

	static final long MATCHA_ICE = 10121L;

	static final long MATCHA_HOT = 10122L;

	// 판매 중단 옵션이 있는 바닐라 라떼(113): 온도 ICE(판매), HOT(판매 중단)
	static final long VANILLA = 113L;

	static final long VANILLA_ICE = 10131L;

	static final long VANILLA_HOT = 10132L;

	// 다른 카페의 아메리카노(201)와 녹차라떼(202)
	static final long OTHER_AMERICANO = 201L;

	static final long OTHER_GREEN_TEA = 202L;

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private ComparisonFixtures() {
	}

	static List<CatalogMenu> catalog() {
		List<CatalogMenu> menus = new ArrayList<>();
		menus.add(menu(AMERICANO, "아메리카노", temperature(1001, opt(AMERICANO_HOT, "HOT"), opt(AMERICANO_ICE, "ICE"))));
		menus.add(menu(LATTE, "카페 라떼", temperature(1021, opt(LATTE_HOT, "HOT"), opt(LATTE_ICE, "ICE")),
				size(1022, opt(LATTE_TALL, "Tall"), opt(LATTE_GRANDE, "Grande"))));
		menus.add(menu(ICED_TEA, "아이스티", temperature(1031, opt(ICED_TEA_ICE, "ICE"))));
		menus.add(menu(SPLIT_HOT, "카페 아메리카노 (HOT)", temperature(1041, opt(SPLIT_HOT_HOT, "HOT")),
				size(1042, opt(SPLIT_HOT_TALL, "Tall"), opt(SPLIT_HOT_GRANDE, "Grande"))));
		menus.add(menu(SPLIT_ICE, "카페 아메리카노 (ICE)", temperature(1051, opt(SPLIT_ICE_ICE, "ICE")),
				size(1052, opt(SPLIT_ICE_TALL, "Tall"), opt(SPLIT_ICE_GRANDE, "Grande"))));
		menus.add(menu(ADE, "자몽에이드", temperature(1071, opt(ADE_ICE, "ICE"))));
		menus.add(menu(MOCHA, "카페 모카", temperature(1081, opt(MOCHA_HOT, "HOT"), opt(MOCHA_ICE, "ICE")),
				new CatalogGroup(1082, "토핑", 0, 1, List.of(opt(MOCHA_WHIP, "휘핑")))));
		menus.add(menu(STRAWBERRY_A, "딸기라떼", temperature(1091, opt(STRAWBERRY_A_ICE, "ICE"))));
		menus.add(menu(STRAWBERRY_B, "딸기라떼", temperature(1101, opt(STRAWBERRY_B_ICE, "ICE"))));
		menus.add(new CatalogMenu(SEASON, CAFE, "시즌 라떼", false,
				List.of(temperature(1111, opt(SEASON_ICE, "ICE")))));
		menus.add(menu(MATCHA, "말차 라떼 리뉴얼",
				temperature(1121, opt(MATCHA_ICE, "아이스"), opt(MATCHA_HOT, "HOT"))));
		menus.add(menu(VANILLA, "바닐라 라떼", temperature(1131, opt(VANILLA_ICE, "ICE"),
				new CatalogOption(VANILLA_HOT, "HOT", false))));
		menus.add(new CatalogMenu(OTHER_AMERICANO, OTHER_CAFE, "아메리카노", true,
				List.of(temperature(2011, opt(20111, "HOT"), opt(20112, "ICE")))));
		menus.add(new CatalogMenu(OTHER_GREEN_TEA, OTHER_CAFE, "녹차라떼", true,
				List.of(temperature(2021, opt(20211, "ICE")))));
		return menus;
	}

	static CatalogMenu menu(long id, String name, CatalogGroup... groups) {
		return new CatalogMenu(id, CAFE, name, true, List.of(groups));
	}

	static CatalogGroup temperature(long id, CatalogOption... options) {
		return new CatalogGroup(id, "온도", 1, 1, List.of(options));
	}

	static CatalogGroup size(long id, CatalogOption... options) {
		return new CatalogGroup(id, "사이즈", 1, 1, List.of(options));
	}

	static CatalogOption opt(long id, String name) {
		return new CatalogOption(id, name, true);
	}

	/** 주문 품목. 옵션은 {@code id, groupName, optionName}을 세 개씩 넘긴다. */
	static OrderedItem order(long orderItemId, long menuId, String menuName, int quantity, Object... options) {
		List<OptionLabel> labels = new ArrayList<>();
		for (int i = 0; i < options.length; i += 3) {
			labels.add(new OptionLabel(((Number) options[i]).longValue(), (String) options[i + 1],
					(String) options[i + 2]));
		}
		labels.sort((a, b) -> Long.compare(a.optionId(), b.optionId()));
		List<Long> ids = labels.stream().map(OptionLabel::optionId).toList();
		return new OrderedItem(orderItemId, OrderCombination.of(menuId, ids), menuName, labels, quantity);
	}

	static OrderedItem americanoIce(long orderItemId, int quantity) {
		return order(orderItemId, AMERICANO, "아메리카노", quantity, AMERICANO_ICE, "온도", "ICE");
	}

	static OrderedItem americanoHot(long orderItemId, int quantity) {
		return order(orderItemId, AMERICANO, "아메리카노", quantity, AMERICANO_HOT, "온도", "HOT");
	}

	static OrderedItem latte(long orderItemId, int quantity, long temperatureId, String temperature, long sizeId,
			String size) {
		return order(orderItemId, LATTE, "카페 라떼", quantity, temperatureId, "온도", temperature, sizeId, "사이즈", size);
	}

	static ComparisonInput input(OrderedItem... orders) {
		return new ComparisonInput(CAFE, List.of(orders), catalog());
	}

	static OrderCombination combination(long menuId, Long... optionIds) {
		return OrderCombination.of(menuId, Arrays.asList(optionIds));
	}

	// ---- 추출 응답 ----

	static Map<String, Object> item(String rawText, String name, String temperature, String size, List<String> options,
			Integer quantity, String... issues) {
		Map<String, Object> line = new LinkedHashMap<>();
		line.put("kind", "ITEM");
		line.put("rawText", rawText);
		line.put("rawItemName", name);
		line.put("normalizedMenuName", name);
		line.put("temperature", temperature);
		line.put("size", size);
		line.put("options", options);
		line.put("quantity", quantity);
		line.put("issues", List.of(issues));
		return line;
	}

	static Map<String, Object> region(String... issues) {
		Map<String, Object> line = item(null, null, null, null, null, null, issues);
		line.put("kind", "UNREADABLE_REGION");
		return line;
	}

	static Map<String, Object> unassignedOption(String rawText, String option) {
		Map<String, Object> line = item(rawText, null, null, null, List.of(option), null,
				"OPTION_ATTACHMENT_UNCLEAR");
		line.put("kind", "UNASSIGNED_OPTION");
		return line;
	}

	@SafeVarargs
	static Valid complete(Map<String, Object>... lines) {
		return valid("COMPLETE", lines);
	}

	@SafeVarargs
	static Valid partial(Map<String, Object>... lines) {
		return valid("PARTIAL", lines);
	}

	@SafeVarargs
	static Valid valid(String coverage, Map<String, Object>... lines) {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("schemaVersion", 1);
		document.put("coverage", coverage);
		document.put("lines", List.of(lines));
		return valid(MAPPER.writeValueAsBytes(document));
	}

	static Valid valid(byte[] json) {
		ExtractionValidationResult result = ReceiptExtractionValidator.validate(json);
		assertThat(result).isInstanceOf(Valid.class);
		return (Valid) result;
	}

	static Valid valid(String json) {
		return valid(json.getBytes(StandardCharsets.UTF_8));
	}

}
