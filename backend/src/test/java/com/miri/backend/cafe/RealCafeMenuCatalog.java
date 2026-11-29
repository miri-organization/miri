package com.miri.backend.cafe;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.cafe.RealCafeMenuExpectation.Combination;

/**
 * DB에 적재된 실데이터(ID 900000 미만, 활성 행)에서 주문할 수 있는 판매 조합을 모두 만든다.
 * 그룹마다 활성 옵션 하나씩을 고른 조합이다(실데이터의 그룹은 모두 필수 단일 선택인지 따로 확인한다).
 */
final class RealCafeMenuCatalog {

	record Option(long id, String name, int extraPrice, boolean isDefault) {
	}

	record Group(long id, String name, int minSelect, int maxSelect, List<Option> options) {
	}

	record Menu(long id, String cafe, String category, String name, int basePrice, List<Group> groups) {
	}

	record Sale(Combination combination, long menuId, List<Long> optionIds, int price) {
	}

	private RealCafeMenuCatalog() {
	}

	static List<Menu> menus(JdbcTemplate jdbcTemplate) {
		Map<Long, Menu> menus = new LinkedHashMap<>();
		Map<Long, Group> groups = new LinkedHashMap<>();
		jdbcTemplate.query("""
				SELECT f.name AS cafe, c.name AS category, m.id AS menu_id, m.name AS menu, m.base_price,
				       g.id AS group_id, g.name AS group_name, g.min_select, g.max_select,
				       o.id AS option_id, o.name AS option_name, o.extra_price, o.is_default
				FROM cafe f
				JOIN menu_category c ON c.cafe_id = f.id AND c.is_active
				JOIN menu m ON m.category_id = c.id AND m.is_active
				LEFT JOIN menu_option_group g ON g.menu_id = m.id
				LEFT JOIN menu_option o ON o.group_id = g.id AND o.is_active
				WHERE f.is_active AND f.id < 900000
				ORDER BY f.display_order, c.display_order, m.display_order, m.id, g.display_order, g.id,
				         o.display_order, o.id
				""", rs -> {
			Menu menu = menus.computeIfAbsent(rs.getLong("menu_id"), id -> {
				try {
					return new Menu(id, rs.getString("cafe"), rs.getString("category"), rs.getString("menu"),
							rs.getInt("base_price"), new ArrayList<>());
				}
				catch (java.sql.SQLException e) {
					throw new IllegalStateException(e);
				}
			});
			long groupId = rs.getLong("group_id");
			if (rs.wasNull()) {
				return;
			}
			Group group = groups.get(groupId);
			if (group == null) {
				group = new Group(groupId, rs.getString("group_name"), rs.getInt("min_select"),
						rs.getInt("max_select"), new ArrayList<>());
				groups.put(groupId, group);
				menu.groups().add(group);
			}
			long optionId = rs.getLong("option_id");
			if (!rs.wasNull()) {
				group.options().add(new Option(optionId, rs.getString("option_name"), rs.getInt("extra_price"),
						rs.getBoolean("is_default")));
			}
		});
		return new ArrayList<>(menus.values());
	}

	static List<Sale> sales(JdbcTemplate jdbcTemplate) {
		List<Sale> sales = new ArrayList<>();
		for (Menu menu : menus(jdbcTemplate)) {
			combine(menu, 0, new ArrayList<>(), sales);
		}
		return sales;
	}

	private static void combine(Menu menu, int index, List<Option> chosen, List<Sale> sales) {
		if (index == menu.groups().size()) {
			String temperature = null;
			String size = null;
			int price = menu.basePrice();
			for (int i = 0; i < chosen.size(); i++) {
				String group = menu.groups().get(i).name();
				if (RealCafeMenuExpectation.TEMPERATURE_GROUP.equals(group)) {
					temperature = chosen.get(i).name();
				}
				else if (RealCafeMenuExpectation.SIZE_GROUP.equals(group)) {
					size = chosen.get(i).name();
				}
				price += chosen.get(i).extraPrice();
			}
			sales.add(new Sale(new Combination(menu.cafe(), menu.category(), menu.name(), temperature, size), menu.id(),
					chosen.stream().map(Option::id).toList(), price));
			return;
		}
		for (Option option : menu.groups().get(index).options()) {
			chosen.add(option);
			combine(menu, index + 1, chosen, sales);
			chosen.removeLast();
		}
	}

}
