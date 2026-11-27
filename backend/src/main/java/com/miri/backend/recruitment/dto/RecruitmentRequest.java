package com.miri.backend.recruitment.dto;

import java.time.OffsetDateTime;

import com.miri.backend.recruitment.dto.StrictJsonDeserializers.IntegerOnly;
import com.miri.backend.recruitment.dto.StrictJsonDeserializers.LongOnly;
import com.miri.backend.recruitment.dto.StrictJsonDeserializers.OffsetDateTimeOnly;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 작성과 수정(전체 교체)에 함께 쓴다. 숫자는 JSON 정수만, 시각은 오프셋이 있는 ISO-8601 문자열만 받는다.
 */
public record RecruitmentRequest(
		@NotNull String title,
		@NotNull @JsonDeserialize(using = LongOnly.class) Long cafeId,
		@NotNull String pickupPlace,
		@NotNull @JsonDeserialize(using = OffsetDateTimeOnly.class) OffsetDateTime deadlineAt,
		@NotNull @JsonDeserialize(using = OffsetDateTimeOnly.class) OffsetDateTime expectedReturnAt,
		@NotNull @JsonDeserialize(using = IntegerOnly.class) Integer maxQuantity) {
}
