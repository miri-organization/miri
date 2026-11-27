package com.miri.backend.cafe.dto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.cafe.domain.MenuCategory;

public record CafeMenusResponse(Long cafeId, String cafeName, List<Category> categories) {

	/**
	 * 메뉴는 카테고리 순서로 정렬되어 있어야 한다. 활성 메뉴가 없는 카테고리는 응답에 나오지 않는다.
	 */
	public static CafeMenusResponse of(Cafe cafe, List<Menu> menus) {
		Map<MenuCategory, List<MenuItem>> grouped = new LinkedHashMap<>();
		for (Menu menu : menus) {
			grouped.computeIfAbsent(menu.getCategory(), category -> new ArrayList<>()).add(MenuItem.from(menu));
		}
		List<Category> categories = grouped.entrySet().stream()
				.map(entry -> new Category(entry.getKey().getId(), entry.getKey().getName(), entry.getValue()))
				.toList();
		return new CafeMenusResponse(cafe.getId(), cafe.getName(), categories);
	}

	public record Category(Long categoryId, String name, List<MenuItem> menus) {
	}

	public record MenuItem(Long menuId, String name, int basePrice) {

		static MenuItem from(Menu menu) {
			return new MenuItem(menu.getId(), menu.getName(), menu.getBasePrice());
		}

	}

}
