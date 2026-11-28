package com.miri.backend.participation.domain;

import java.util.List;

/**
 * 요청한 주문 한 줄. 가격과 이름은 받지 않는다(ORD-18).
 */
public record OrderLine(Long menuId, List<Long> optionIds, int quantity) {

	public OrderCombination combination() {
		return OrderCombination.of(menuId, optionIds);
	}

}
