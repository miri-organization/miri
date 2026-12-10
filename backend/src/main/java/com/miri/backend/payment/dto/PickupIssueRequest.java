package com.miri.backend.payment.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 미수령 신고(A8). 사유는 앞뒤 공백 제거 후 1~100자이며 줄바꿈과 제어 문자를 쓸 수 없다(400 {@code INVALID_PICKUP_ISSUE_REASON}).
 * 사유가 없으면 400 {@code INVALID_INPUT}이다.
 */
public record PickupIssueRequest(@NotNull String reason) {
}
