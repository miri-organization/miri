package com.miri.backend.purchase.dto;

import java.util.List;

import com.miri.backend.purchase.domain.AmountLine;
import com.miri.backend.purchase.dto.PurchaseJsonDeserializers.IntegerOnly;
import com.miri.backend.purchase.dto.PurchaseJsonDeserializers.LongOnly;

import org.jspecify.annotations.Nullable;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 참여자별 요청 금액의 부분 저장(구매 정책 6.2). 요청에 담긴 참여만 바꾼다. 금액을 주면 수동 금액으로 저장하고,
 * {@code requestedAmount: null}(또는 생략)이면 수동 금액을 지우고 자동 계산 금액으로 되돌린다(2026.12.10, 기존 J1 변경).
 */
public record PurchaseAmountsRequest(@NotNull List<@NotNull @Valid Item> amounts) {

	public List<AmountLine> toLines() {
		return amounts.stream().map(item -> new AmountLine(item.participationId(), item.requestedAmount())).toList();
	}

	@Schema(name = "PurchaseAmountsRequestItem")
	public record Item(
			@NotNull @JsonDeserialize(using = LongOnly.class) Long participationId,
			@Nullable @JsonDeserialize(using = IntegerOnly.class) Integer requestedAmount) {
	}

}
