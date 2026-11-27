package com.miri.backend.participation.domain;

import java.util.Collection;
import java.util.List;

/**
 * 같은 품목인지 판단하는 키. 메뉴 ID와 정렬한 옵션 ID 목록이 같으면 같은 조합이다(P2, ORD-14).
 */
public record OrderCombination(Long menuId, List<Long> optionIds) {

	public static OrderCombination of(Long menuId, Collection<Long> optionIds) {
		return new OrderCombination(menuId, optionIds.stream().sorted().toList());
	}

}
