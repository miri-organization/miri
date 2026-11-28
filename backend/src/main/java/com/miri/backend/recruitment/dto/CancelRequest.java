package com.miri.backend.recruitment.dto;

import org.jspecify.annotations.Nullable;

import com.miri.backend.recruitment.dto.StrictJsonDeserializers.BooleanOnly;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 취소 요청. {@code confirmNoPurchase}는 PURCHASING 취소에서 담당자의 실제 미구매 확인이며 true여야 한다(구매 정책 9장, G8).
 * OPEN·CLOSED의 취소에서는 보내지 않아도 되고 보내도 무시한다.
 */
public record CancelRequest(@NotNull String reason,
		@JsonDeserialize(using = BooleanOnly.class) @Nullable Boolean confirmNoPurchase) {

	/** 구매 진행 전의 취소. */
	public CancelRequest(String reason) {
		this(reason, null);
	}

}
