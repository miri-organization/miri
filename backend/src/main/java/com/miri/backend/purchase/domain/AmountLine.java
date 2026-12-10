package com.miri.backend.purchase.domain;

import org.jspecify.annotations.Nullable;

/** 요청 금액 저장 요청의 한 참여(구매 정책 6.2). 금액이 null이면 수동 금액을 지우고 자동 계산 금액으로 되돌린다. */
public record AmountLine(Long participationId, @Nullable Integer requestedAmount) {
}
