package com.miri.backend.cafe;

import java.io.IOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 카페·메뉴 실데이터 검증의 기대값.
 *
 * <p>등록 SQL, 변환 도구(generate.py), 매핑 파일을 쓰지 않는다. 원본 시트(source/Menu.csv, source/MenuPrice.csv)와
 * 승인된 등록 범위(2026-11-29 결정)만으로 따로 만든다. 그래서 승인 범위를 변환 도구와 별도로 여기에도 적는다.
 *
 * <p>판매 조합은 (지점명, 카테고리, 메뉴명, 온도 옵션명, 사이즈 옵션명)으로 식별하고 DB ID를 쓰지 않는다.
 */
final class RealCafeMenuExpectation {

	/** 원본 카페 ID → 승인된 지점명과 주소 */
	static final Map<String, Cafe> CAFES = Map.of(
			"CAFE001", new Cafe("빽다방 성남가천대역점", "경기도 성남시 수정구 성남대로 1330"),
			"CAFE002", new Cafe("메가MGC커피 가천대역점", "경기도 성남시 수정구 성남대로 1334 경원프라자 1층 108호"),
			"CAFE003", new Cafe("스타벅스 가천대학교점", "경기도 성남시 수정구 성남대로 1342"));

	/** 등록하지 않는 메뉴: 토피 넛 라떼 */
	static final Set<String> EXCLUDED_MENUS = Set.of("SB029");

	static final String EXCLUDED_MENU_NAME = "토피 넛 라떼";

	/** HOT·ICE 메뉴로 나누는 스타벅스 메뉴 */
	static final Set<String> SPLIT_MENUS = Set.of("SB006", "SB014", "SB015", "SB016", "SB017", "SB018", "SB019",
			"SB020", "SB021", "SB022", "SB038", "SB056");

	/** 나눈 메뉴의 이름: 두 메뉴 모두 온도를 괄호로 붙인다(2026-11-29 사용자 확정). 예: 카페 아메리카노 (ICE) */
	static String splitName(String name, String temperature) {
		return name + " (" + temperature + ")";
	}

	static final String TEMPERATURE_GROUP = "온도";

	static final String SIZE_GROUP = "사이즈";

	static final Map<String, String> SIZE_NAMES = Map.of("숏", "Short", "톨", "Tall", "그란데", "Grande", "벤티", "Venti",
			"솔로", "Solo", "도피오", "Doppio");

	/** 공식 앱·매장 확인 기록인 가격 출처. 나머지는 등록하되 재검증 대상이다 */
	static final Set<String> VERIFIED_SOURCE_PREFIXES = Set.of("팀원 앱 확인", "팀원 매장 확인");

	/** 승인된 등록 수량 */
	static final int CAFE_COUNT = 3;

	static final int CATEGORY_COUNT = 25;

	static final int MENU_COUNT = 381;

	static final int GROUP_COUNT = 449;

	static final int OPTION_COUNT = 735;

	static final int COMBINATION_COUNT = 700;

	static final int REVERIFY_COUNT = 68;

	record Cafe(String name, String address) {
	}

	/** 판매 조합. 온도가 없는 메뉴(병음료)는 temperature가, 사이즈가 하나뿐인 메뉴는 size가 null이다 */
	record Combination(String cafe, String category, String menu, String temperature, String size) {
	}

	/** 판매 조합 → 가격 */
	final Map<Combination, Integer> prices = new LinkedHashMap<>();

	/** 원본 가격 ID → 판매 조합 */
	final Map<String, Combination> byPriceId = new HashMap<>();

	/** 원본 가격 ID → 가격 */
	final Map<String, Integer> priceById = new HashMap<>();

	/** 공식 앱·매장 확인 기록이 아닌 가격의 원본 ID */
	final Set<String> reverifyPriceIds = new HashSet<>();

	/** 나누는 메뉴의 원래 이름 */
	final Set<String> splitMenuNames = new HashSet<>();

	/** 지점별 메뉴 수 */
	final Map<String, Integer> menusPerCafe = new HashMap<>();

	/** 원본 시트의 행 수 중 같은 판매 조합이 두 번 나온 수 */
	int duplicatedSourceRows;

	int categoryCount;

	int menuCount;

	int groupCount;

	int optionCount;

	static RealCafeMenuExpectation load() throws IOException {
		RealCafeMenuExpectation expectation = new RealCafeMenuExpectation();
		Map<String, Map<String, String>> menus = new HashMap<>();
		for (Map<String, String> menu : RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("source/Menu.csv"))) {
			menus.put(menu.get("menu_id"), menu);
			if (SPLIT_MENUS.contains(menu.get("menu_id"))) {
				expectation.splitMenuNames.add(menu.get("menu_name"));
			}
		}
		Map<String, Set<String>> temperatures = new LinkedHashMap<>();
		Map<String, Set<String>> sizes = new LinkedHashMap<>();
		Set<String> categories = new HashSet<>();
		for (Map<String, String> price : RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("source/MenuPrice.csv"))) {
			String menuId = price.get("menu_id");
			if (EXCLUDED_MENUS.contains(menuId)) {
				continue;
			}
			Map<String, String> menu = menus.get(menuId);
			String temperature = "-".equals(price.get("temperature")) ? null : price.get("temperature");
			String size = "단일".equals(price.get("size")) ? null : SIZE_NAMES.get(price.get("size"));
			String name = menu.get("menu_name");
			if (SPLIT_MENUS.contains(menuId)) {
				name = splitName(name, temperature);
			}
			String cafe = CAFES.get(menu.get("cafe_id")).name();
			Combination combination = new Combination(cafe, menu.get("category"), name, temperature, size);
			if (expectation.prices.put(combination, Integer.parseInt(price.get("price_krw"))) != null) {
				expectation.duplicatedSourceRows++;
			}
			expectation.byPriceId.put(price.get("price_id"), combination);
			expectation.priceById.put(price.get("price_id"), Integer.parseInt(price.get("price_krw")));
			if (VERIFIED_SOURCE_PREFIXES.stream().noneMatch(price.get("source")::startsWith)) {
				expectation.reverifyPriceIds.add(price.get("price_id"));
			}
			String menuKey = cafe + "\u0000" + combination.category() + "\u0000" + name;
			temperatures.computeIfAbsent(menuKey, key -> new HashSet<>());
			sizes.computeIfAbsent(menuKey, key -> new HashSet<>());
			if (temperature != null) {
				temperatures.get(menuKey).add(temperature);
			}
			if (size != null) {
				sizes.get(menuKey).add(size);
			}
			categories.add(cafe + "\u0000" + combination.category());
		}
		// 메뉴마다 온도 그룹(온도가 있을 때)과 사이즈 그룹(사이즈가 표시될 때)을 둔다.
		expectation.categoryCount = categories.size();
		expectation.menuCount = temperatures.size();
		for (String menuKey : temperatures.keySet()) {
			expectation.menusPerCafe.merge(menuKey.substring(0, menuKey.indexOf('\u0000')), 1, Integer::sum);
			for (Set<String> options : List.of(temperatures.get(menuKey), sizes.get(menuKey))) {
				if (!options.isEmpty()) {
					expectation.groupCount++;
					expectation.optionCount += options.size();
				}
			}
		}
		return expectation;
	}

}
