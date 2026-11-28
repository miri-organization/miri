package com.miri.backend.recruitment.dto;

import com.miri.backend.recruitment.dto.StrictJsonDeserializers.StringOnly;

import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 담당자 공지 교체(공지·내 활동 정책 2.3). 삭제는 제공하지 않는다(H4).
 * {@code body}는 JSON 문자열만 받는다. 숫자·불리언·배열·객체는 400 INVALID_INPUT, null과 누락은 {@code @NotNull}이 거부한다.
 */
public record NoticeRequest(@NotNull @JsonDeserialize(using = StringOnly.class) String body) {
}
