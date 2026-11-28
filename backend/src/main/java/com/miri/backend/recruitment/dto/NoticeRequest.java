package com.miri.backend.recruitment.dto;

import jakarta.validation.constraints.NotNull;

/** 담당자 공지 교체(공지·내 활동 정책 2.3). 삭제는 제공하지 않는다(H4). */
public record NoticeRequest(@NotNull String body) {
}
