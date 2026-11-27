package com.miri.backend.cafe;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * 카탈로그는 애플리케이션이 쓰지 않으므로 테스트도 운영자처럼 SQL로 데이터를 넣는다.
 */
public record CafeMenuFixture(JdbcTemplate jdbcTemplate) {

	public void cafe(long id, String name, @Nullable String address, int displayOrder, boolean active) {
		jdbcTemplate.update("INSERT INTO cafe (id, name, address, display_order, is_active) VALUES (?, ?, ?, ?, ?)",
				id, name, address, displayOrder, active);
	}

	public void category(long id, long cafeId, String name, int displayOrder, boolean active) {
		jdbcTemplate.update(
				"INSERT INTO menu_category (id, cafe_id, name, display_order, is_active) VALUES (?, ?, ?, ?, ?)",
				id, cafeId, name, displayOrder, active);
	}

	public void menu(long id, long categoryId, String name, int basePrice, int displayOrder, boolean active) {
		jdbcTemplate.update("INSERT INTO menu (id, category_id, name, base_price, display_order, is_active) "
				+ "VALUES (?, ?, ?, ?, ?, ?)", id, categoryId, name, basePrice, displayOrder, active);
	}

	public void group(long id, long menuId, String name, int minSelect, int maxSelect, int displayOrder) {
		jdbcTemplate.update("INSERT INTO menu_option_group (id, menu_id, name, min_select, max_select, display_order) "
				+ "VALUES (?, ?, ?, ?, ?, ?)", id, menuId, name, minSelect, maxSelect, displayOrder);
	}

	public void option(long id, long groupId, String name, int extraPrice, boolean isDefault, int displayOrder,
			boolean active) {
		jdbcTemplate.update("INSERT INTO menu_option "
				+ "(id, group_id, name, extra_price, is_default, display_order, is_active) VALUES (?, ?, ?, ?, ?, ?, ?)",
				id, groupId, name, extraPrice, isDefault, displayOrder, active);
	}

	/** FK가 RESTRICT이므로 자식부터 지운다. */
	public void deleteAll() {
		jdbcTemplate.update("DELETE FROM menu_option");
		jdbcTemplate.update("DELETE FROM menu_option_group");
		jdbcTemplate.update("DELETE FROM menu");
		jdbcTemplate.update("DELETE FROM menu_category");
		jdbcTemplate.update("DELETE FROM cafe");
	}

}
