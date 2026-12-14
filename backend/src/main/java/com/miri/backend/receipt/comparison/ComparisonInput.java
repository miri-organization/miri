package com.miri.backend.receipt.comparison;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 비교 입력. 모집의 카페, 마감 주문 품목 스냅샷, 그 카페의 카탈로그다. DB 조회는 이 모델을 만드는 쪽(Task 8-6의 결과 반영
 * 단계)이 맡고, 비교는 이 값만으로 DB 없이 수행한다. 다른 카페의 메뉴가 섞여 있으면 후보에서 제외한다.
 */
public record ComparisonInput(long cafeId, List<OrderedItem> orderedItems, List<CatalogMenu> catalog,
		ReceiptLayout layout) {

	public ComparisonInput(long cafeId, List<OrderedItem> orderedItems, List<CatalogMenu> catalog) {
		this(cafeId, orderedItems, catalog, ReceiptLayout.COMMON);
	}

	public ComparisonInput {
		Objects.requireNonNull(layout, "layout");
		orderedItems = List.copyOf(orderedItems);
		catalog = List.copyOf(catalog);
		Map<Long, CatalogMenu> menus = new HashMap<>();
		Map<Long, Long> optionOwners = new HashMap<>();
		for (CatalogMenu menu : catalog) {
			if (menus.putIfAbsent(menu.menuId(), menu) != null) {
				throw new IllegalArgumentException("Duplicate catalog menu");
			}
			for (CatalogMenu.CatalogGroup group : menu.groups()) {
				for (CatalogMenu.CatalogOption option : group.options()) {
					if (optionOwners.putIfAbsent(option.optionId(), menu.menuId()) != null) {
						throw new IllegalArgumentException("Duplicate catalog option");
					}
				}
			}
		}
		Set<Long> orderItemIds = new HashSet<>();
		for (OrderedItem item : orderedItems) {
			if (!orderItemIds.add(item.orderItemId())) {
				throw new IllegalArgumentException("Duplicate order item");
			}
			long menuId = item.combination().menuId();
			CatalogMenu menu = menus.get(menuId);
			if (menu != null && menu.cafeId() != cafeId) {
				throw new IllegalArgumentException("Ordered menu belongs to another cafe");
			}
			for (Long optionId : item.combination().optionIds()) {
				Long owner = optionOwners.putIfAbsent(optionId, menuId);
				if (owner != null && owner != menuId) {
					throw new IllegalArgumentException("Ordered option belongs to another menu");
				}
			}
		}
	}

}
