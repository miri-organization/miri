package com.miri.backend.recruitment.dto;

import java.time.OffsetDateTime;

import com.miri.backend.recruitment.dto.StrictJsonDeserializers.OffsetDateTimeOnly;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/** 예상 복귀 시각 변경(공지·내 활동 정책 3장). 시각 형식은 모집 요청과 같다(모집 정책 17장). */
public record ExpectedReturnRequest(
		@NotNull @JsonDeserialize(using = OffsetDateTimeOnly.class) OffsetDateTime expectedReturnAt) {
}
