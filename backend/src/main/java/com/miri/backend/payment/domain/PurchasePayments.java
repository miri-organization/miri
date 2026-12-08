package com.miri.backend.payment.domain;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 결제 필수 모집의 구매 대상 판정 결과(D4, 설계서 9.5.5). 구매 시작 이후에는 새 승인과 참여자 취소가 생기지 않으므로 바뀌지 않는다.
 * 결제 필수가 아닌 모집은 {@link #notRequired()}로 모든 참여자가 구매 대상이다(기존 동작).
 *
 * @param targetMemberIds 구매 대상 회원(담당자 포함)
 * @param payments 구매 대상 비담당 참여자의 결제(회원 ID → 결제)
 */
public record PurchasePayments(boolean paymentRequired, Set<Long> targetMemberIds, Map<Long, Payment> payments) {

	public PurchasePayments {
		targetMemberIds = Set.copyOf(targetMemberIds);
		payments = Map.copyOf(payments);
	}

	public static PurchasePayments notRequired() {
		return new PurchasePayments(false, Set.of(), Map.of());
	}

	public boolean isTarget(Long memberId) {
		return !paymentRequired || targetMemberIds.contains(memberId);
	}

	public Optional<Payment> payment(Long memberId) {
		return Optional.ofNullable(payments.get(memberId));
	}

}
