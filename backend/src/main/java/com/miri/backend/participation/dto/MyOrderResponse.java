package com.miri.backend.participation.dto;

import java.util.List;

import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.Participation;

/**
 * 내 주문. 금액은 등록된 가격으로 계산한 예상 금액이며 최종 요청 금액(M8)과 다르다.
 */
public record MyOrderResponse(Long recruitmentId, List<Item> items, int totalQuantity, long expectedAmount) {

	public static MyOrderResponse of(Long recruitmentId, Participation participation) {
		List<Item> items = participation.getItems().stream().map(Item::from).toList();
		return new MyOrderResponse(recruitmentId, items, participation.totalQuantity(), participation.expectedAmount());
	}

	public record Item(Long orderItemId, Long menuId, String menuName, int basePrice, List<Option> options,
			int unitPrice, int quantity, long lineAmount) {

		static Item from(OrderItem item) {
			return new Item(item.getId(), item.getMenu().getId(), item.getMenuName(), item.getBasePrice(),
					item.getOptions().stream().map(Option::from).toList(), item.getUnitPrice(), item.getQuantity(),
					item.lineAmount());
		}

	}

	public record Option(Long optionId, String groupName, String optionName, int extraPrice) {

		static Option from(OrderItemOption option) {
			return new Option(option.getMenuOptionId(), option.getGroupName(), option.getOptionName(),
					option.getExtraPrice());
		}

	}

}
