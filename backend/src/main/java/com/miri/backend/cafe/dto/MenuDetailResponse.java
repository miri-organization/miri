package com.miri.backend.cafe.dto;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.cafe.domain.MenuOption;
import com.miri.backend.cafe.domain.MenuOptionGroup;

import io.swagger.v3.oas.annotations.media.Schema;

public record MenuDetailResponse(Long menuId, Long cafeId, Long categoryId, String name, int basePrice,
		List<OptionGroup> optionGroups) {

	/**
	 * 옵션은 그룹 순서로 정렬되어 있어야 한다. 카테고리와 카페는 함께 조회되어 있어야 한다.
	 */
	public static MenuDetailResponse of(Menu menu, List<MenuOption> options) {
		Map<MenuOptionGroup, List<Option>> grouped = new LinkedHashMap<>();
		for (MenuOption option : options) {
			grouped.computeIfAbsent(option.getGroup(), group -> new ArrayList<>()).add(Option.from(option));
		}
		List<OptionGroup> optionGroups = grouped.entrySet().stream()
				.map(entry -> OptionGroup.of(entry.getKey(), entry.getValue()))
				.toList();
		return new MenuDetailResponse(menu.getId(), menu.getCategory().getCafe().getId(), menu.getCategory().getId(),
				menu.getName(), menu.getBasePrice(), optionGroups);
	}

	public record OptionGroup(Long groupId, String name, int minSelect, int maxSelect, List<Option> options) {

		static OptionGroup of(MenuOptionGroup group, List<Option> options) {
			return new OptionGroup(group.getId(), group.getName(), group.getMinSelect(), group.getMaxSelect(),
					options);
		}

	}

	@Schema(name = "MenuDetailResponseOption")
	public record Option(Long optionId, String name, int extraPrice, boolean isDefault) {

		static Option from(MenuOption option) {
			return new Option(option.getId(), option.getName(), option.getExtraPrice(), option.isDefaultOption());
		}

	}

}
