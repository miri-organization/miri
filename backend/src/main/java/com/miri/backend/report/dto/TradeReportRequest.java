package com.miri.backend.report.dto;

import org.jspecify.annotations.Nullable;

import com.miri.backend.report.dto.ReportJsonDeserializers.LongOnly;
import com.miri.backend.report.dto.ReportJsonDeserializers.StringOnly;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 일반 거래 신고(설계 §6). 신고자·피신고자 회원 ID는 받지 않는다(보내도 무시한다). 비담당 참여자는 자기 정산 몫으로 담당자를
 * 신고하므로 {@code participationId}를 보내지 않고, 담당자는 신고할 참여의 {@code participationId}를 보낸다.
 * 형식이 다른 값(숫자 사유, 문자열 ID 등)과 누락은 400 {@code INVALID_INPUT}이다.
 */
public record TradeReportRequest(
		@Schema(allowableValues = { "NO_SHOW", "ORDER_MISMATCH", "INAPPROPRIATE_CONDUCT", "OTHER" })
		@NotNull @JsonDeserialize(using = StringOnly.class) String reason,
		@Schema(description = "앞뒤 공백 제거 후 1~300자. 줄바꿈과 제어 문자 불가", maxLength = 300)
		@NotNull @JsonDeserialize(using = StringOnly.class) String detail,
		@Schema(description = "담당자만 필수. 참여자는 생략") @JsonDeserialize(using = LongOnly.class) @Nullable Long participationId) {
}
