package com.miri.backend.purchase.dto;

import com.miri.backend.purchase.dto.PurchaseJsonDeserializers.BooleanOnly;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 정상 구매 일괄 반영. 예외 결과를 덮어쓰려면 overwrite가 true여야 한다(G6). */
public record ApplyAllRequest(@NotNull @JsonDeserialize(using = BooleanOnly.class) Boolean overwrite) {
}
