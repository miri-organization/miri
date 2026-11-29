package com.miri.backend.participation.dto;

import java.util.List;

import com.miri.backend.participation.domain.OrderLine;
import com.miri.backend.participation.dto.OrderJsonDeserializers.IntegerOnly;
import com.miri.backend.participation.dto.OrderJsonDeserializers.LongOnly;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 내 주문 전체(P1). 가격과 메뉴명은 받지 않으며, 보내도 무시한다. 옵션이 없는 메뉴는 빈 배열을 보낸다.
 */
public record OrderRequest(@NotNull List<@NotNull @Valid Item> items) {

	public List<OrderLine> toLines() {
		return items.stream().map(item -> new OrderLine(item.menuId(), item.optionIds(), item.quantity())).toList();
	}

	@Schema(name = "OrderRequestItem")
	public record Item(
			@NotNull @JsonDeserialize(using = LongOnly.class) Long menuId,
			@NotNull @JsonDeserialize(contentUsing = LongOnly.class) List<@NotNull Long> optionIds,
			@NotNull @JsonDeserialize(using = IntegerOnly.class) Integer quantity) {
	}

}
