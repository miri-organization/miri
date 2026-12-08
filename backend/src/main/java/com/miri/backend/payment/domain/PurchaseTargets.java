package com.miri.backend.payment.domain;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 결제 필수 모집의 구매 대상 판정(D4, 설계서 9.5.5). 담당자이거나, 참여자 취소 환불이 없는 PAID 결제를 가진 참여자가 구매 대상이다.
 *
 * <p>구매 시작 이후에는 새 승인(구매 시작 제한, D19)과 참여자 취소(구매 시작 전만 가능, D5)가 생기지 않으므로 판정이 바뀌지 않는다.
 * 그래서 별도 컬럼 없이 결제와 환불 기록에서 계산한다.
 */
public final class PurchaseTargets {

	private PurchaseTargets() {
	}

	/**
	 * 구매 대상 회원 ID. 담당자는 결제와 무관하게 항상 포함한다.
	 * @param payments 이 모집의 결제 시도 전체
	 * @param cancels 이 모집 결제의 환불 거래 전체
	 */
	public static Set<Long> memberIds(Long hostId, Collection<Payment> payments, Collection<PaymentCancel> cancels) {
		Set<Long> participantCancelled = cancels.stream()
				.filter(cancel -> cancel.getReasonType() == PaymentCancelReason.PARTICIPANT_CANCELLED)
				.map(cancel -> cancel.getPayment().getId()).collect(Collectors.toSet());
		Set<Long> targets = new HashSet<>();
		targets.add(hostId);
		payments.stream()
				.filter(payment -> payment.getStatus() == PaymentStatus.PAID
						&& !participantCancelled.contains(payment.getId()))
				.forEach(payment -> targets.add(payment.getMember().getId()));
		return targets;
	}

}
