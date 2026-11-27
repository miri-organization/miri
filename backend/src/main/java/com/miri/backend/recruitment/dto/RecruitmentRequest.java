package com.miri.backend.recruitment.dto;

import java.time.OffsetDateTime;

import jakarta.validation.constraints.NotNull;

/**
 * 작성과 수정(전체 교체)에 함께 쓴다. 시각은 오프셋이 있는 ISO-8601만 받기 위해 OffsetDateTime으로 받는다.
 */
public record RecruitmentRequest(
		@NotNull String title,
		@NotNull Long cafeId,
		@NotNull String pickupPlace,
		@NotNull OffsetDateTime deadlineAt,
		@NotNull OffsetDateTime expectedReturnAt,
		@NotNull Integer maxQuantity) {
}
