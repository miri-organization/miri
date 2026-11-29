package com.miri.backend.purchase.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.miri.backend.purchase.domain.PurchaseLine;
import com.miri.backend.purchase.dto.PurchaseJsonDeserializers.IntegerOnly;
import com.miri.backend.purchase.dto.PurchaseJsonDeserializers.LongOnly;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 실제 구매 수량과 사유의 부분 저장(구매 정책 4.2). 요청에 담긴 품목만 바꾸며, 각 품목은 실제 수량과 사유를 함께 교체한다.
 */
public record PurchaseItemsRequest(@NotNull List<@NotNull @Valid Item> items) {

	public List<PurchaseLine> toLines() {
		return items.stream().map(item -> new PurchaseLine(item.orderItemId(), item.actualQuantity(), item.shortageReason()))
				.toList();
	}

	@Schema(name = "PurchaseItemsRequestItem")
	public record Item(
			@NotNull @JsonDeserialize(using = LongOnly.class) Long orderItemId,
			@NotNull @JsonDeserialize(using = IntegerOnly.class) Integer actualQuantity,
			@Nullable String shortageReason) {
	}

}
