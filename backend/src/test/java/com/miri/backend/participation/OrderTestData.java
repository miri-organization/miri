package com.miri.backend.participation;

import java.util.Arrays;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.cafe.CafeMenuFixture;

/**
 * 주문 테스트용 카탈로그와 요청 본문. 가격은 계산을 확인하기 쉬운 값으로 둔다.
 *
 * <pre>
 * 카페 1 (판매 중)
 *   메뉴 100 아메리카노 1500  [그룹 1000 온도 1~1: 5000 HOT 0, 5001 ICE 500]
 *                            [그룹 1001 샷 0~2: 5010 1샷 500, 5011 2샷 1000, 5012 판매 중단]
 *   메뉴 101 크로플 3000 (옵션 없음)
 *   메뉴 102 판매 중단 메뉴
 *   메뉴 103 필수 그룹의 옵션이 모두 판매 중단 [그룹 1030 1~1: 5030 판매 중단]
 *   메뉴 110 (판매 중단 카테고리)
 * 카페 2 (판매 중): 메뉴 200
 * </pre>
 */
public final class OrderTestData {

	public static final long CAFE = 1;

	public static final long OTHER_CAFE = 2;

	private OrderTestData() {
	}

	public static void catalog(JdbcTemplate jdbcTemplate) {
		CafeMenuFixture cafes = new CafeMenuFixture(jdbcTemplate);
		cafes.cafe(CAFE, "가천커피", null, 0, true);
		cafes.cafe(OTHER_CAFE, "다른카페", null, 1, true);
		cafes.category(10, CAFE, "커피", 0, true);
		cafes.category(11, CAFE, "판매중단 카테고리", 1, false);
		cafes.category(20, OTHER_CAFE, "커피", 0, true);
		cafes.menu(100, 10, "아메리카노", 1500, 0, true);
		cafes.menu(101, 10, "크로플", 3000, 1, true);
		cafes.menu(102, 10, "판매중단 메뉴", 2000, 2, false);
		cafes.menu(103, 10, "주문불가 메뉴", 2000, 3, true);
		cafes.menu(110, 11, "숨은 메뉴", 2000, 0, true);
		cafes.menu(200, 20, "다른 지점 메뉴", 1000, 0, true);
		cafes.group(1000, 100, "온도", 1, 1, 0);
		cafes.group(1001, 100, "샷 추가", 0, 2, 1);
		cafes.group(1030, 103, "온도", 1, 1, 0);
		cafes.option(5000, 1000, "HOT", 0, true, 0, true);
		cafes.option(5001, 1000, "ICE", 500, false, 1, true);
		cafes.option(5010, 1001, "1샷", 500, false, 0, true);
		cafes.option(5011, 1001, "2샷", 1000, false, 1, true);
		cafes.option(5012, 1001, "3샷", 1500, false, 2, false);
		cafes.option(5030, 1030, "ICE", 0, true, 0, false);
	}

	/** item(100, 2, 5000, 5010) → {"menuId":100,"optionIds":[5000,5010],"quantity":2} */
	public static String item(long menuId, int quantity, long... optionIds) {
		String options = Arrays.stream(optionIds).mapToObj(Long::toString).collect(Collectors.joining(","));
		return "{\"menuId\":%d,\"optionIds\":[%s],\"quantity\":%d}".formatted(menuId, options, quantity);
	}

	public static String order(String... items) {
		return "{\"items\":[" + String.join(",", items) + "]}";
	}

}
