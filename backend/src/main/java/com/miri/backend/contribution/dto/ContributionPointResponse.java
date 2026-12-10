package com.miri.backend.contribution.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 내 기여 포인트(설계 §6). 만료된 미종결 예약은 가용 잔액에 포함하고 예약 중에서 뺀다. */
public record ContributionPointResponse(
		@Schema(description = "사용 가능 포인트. 저장 잔액에 7일이 지난 미종결 예약을 더한 값", example = "4") long availablePoints,
		@Schema(description = "예약 중 포인트. 기한 안의 미종결 예약 수", example = "1") long reservedPoints) {
}
