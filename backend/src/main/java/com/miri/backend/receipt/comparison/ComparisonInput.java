package com.miri.backend.receipt.comparison;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 비교 입력. 모집의 카페, 마감 주문 품목 스냅샷, 그 카페의 카탈로그다. DB 조회는 이 모델을 만드는 쪽(Task 8-6의 결과 반영
 * 단계)이 맡고, 비교는 이 값만으로 DB 없이 수행한다. 다른 카페의 메뉴가 섞여 있으면 후보에서 제외한다.
 */
public record ComparisonInput(long cafeId, List<OrderedItem> orderedItems, List<CatalogMenu> catalog) {

	public ComparisonInput {
		orderedItems = List.copyOf(orderedItems);
		catalog = List.copyOf(catalog);
		Set<Long> menuIds = new HashSet<>();
		Set<Long> optionIds = new HashSet<>();
		for (CatalogMenu menu : catalog) {
			if (!menuIds.add(menu.menuId())) {
				throw new IllegalArgumentException("Duplicate catalog menu");
			}
			for (CatalogMenu.CatalogGroup group : menu.groups()) {
				for (CatalogMenu.CatalogOption option : group.options()) {
					if (!optionIds.add(option.optionId())) {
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
		}
	}

}
