package com.miri.backend.purchase.domain;

/** 요청 금액 저장 요청의 한 참여(구매 정책 6.2). */
public record AmountLine(Long participationId, int requestedAmount) {
}
