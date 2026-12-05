package com.miri.backend.receipt.comparison;

import java.util.Objects;

/**
 * 옵션 표시 정보(계약서 §1 {@code option_labels}의 {@code {optionId, groupName, optionName}}). 주문 조합은 주문 시점
 * 스냅샷({@code order_item_option}), 추가 조합은 매칭 시점의 카탈로그 값이다.
 */
public record OptionLabel(long optionId, String groupName, String optionName) {

	public OptionLabel {
		Objects.requireNonNull(groupName, "groupName");
		Objects.requireNonNull(optionName, "optionName");
	}

}
