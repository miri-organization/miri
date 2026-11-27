package com.miri.backend.participation.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 품목에서 선택한 옵션의 주문 시점 스냅샷. 옵션 원본이 바뀌어도 이 값은 바뀌지 않는다.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderItemOption {

	@Column(name = "menu_option_id", nullable = false)
	private Long menuOptionId;

	@Column(name = "group_name", nullable = false, length = 40)
	private String groupName;

	@Column(name = "option_name", nullable = false, length = 40)
	private String optionName;

	@Column(name = "extra_price", nullable = false)
	private int extraPrice;

	public OrderItemOption(Long menuOptionId, String groupName, String optionName, int extraPrice) {
		this.menuOptionId = menuOptionId;
		this.groupName = groupName;
		this.optionName = optionName;
		this.extraPrice = extraPrice;
	}

}
