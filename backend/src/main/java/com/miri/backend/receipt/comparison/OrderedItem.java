package com.miri.backend.receipt.comparison;

import java.util.List;
import java.util.Objects;

import com.miri.backend.participation.domain.OrderCombination;

/**
 * 비교에 쓰는 마감 주문 품목 하나의 스냅샷. {@code order_item}과 {@code order_item_option}의 주문 시점 값을 그대로 옮긴다.
 *
 * <p>사전 주문 수량({@code quantity})만 쓴다. 실제 구매 수량, 미구매 사유, 금액은 비교 입력이 아니다. 옵션 표시 정보는
 * 옵션 ID 오름차순이며 조합의 옵션 ID와 같아야 한다.
 *
 * @param orderItemId 주문 품목 ID. 같은 조합의 표시 정보는 가장 작은 ID(가장 먼저 주문한 품목)의 스냅샷을 쓴다
 * @param combination 기존 {@link OrderCombination}(메뉴 ID, 정렬된 옵션 ID)
 * @param menuName 주문 시점 메뉴명
 * @param options 주문 시점 옵션 스냅샷
 * @param quantity 사전 주문 수량(1 이상)
 */
public record OrderedItem(long orderItemId, OrderCombination combination, String menuName, List<OptionLabel> options,
		int quantity) {

	public OrderedItem {
		Objects.requireNonNull(combination, "combination");
		Objects.requireNonNull(combination.menuId(), "menuId");
		Objects.requireNonNull(menuName, "menuName");
		options = List.copyOf(options);
		combination = OrderCombination.of(combination.menuId(), combination.optionIds());
		if (quantity < 1) {
			throw new IllegalArgumentException("Ordered quantity must be positive");
		}
		List<Long> labelIds = options.stream().map(OptionLabel::optionId).toList();
		if (!labelIds.equals(combination.optionIds()) || labelIds.stream().distinct().count() != labelIds.size()) {
			throw new IllegalArgumentException("Option snapshots must match the sorted, distinct combination options");
		}
	}

}
