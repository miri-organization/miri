package com.miri.backend.purchase.domain;

import org.jspecify.annotations.Nullable;

/** 실제 구매 수량 저장 요청의 한 품목. 품목의 실제 수량과 사유를 함께 교체한다(구매 정책 11장 I1). */
public record PurchaseLine(Long orderItemId, int actualQuantity, @Nullable String shortageReason) {
}
