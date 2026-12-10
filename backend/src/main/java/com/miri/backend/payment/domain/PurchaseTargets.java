package com.miri.backend.payment.domain;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import com.miri.backend.global.error.ErrorCode;

/**
 * 결제 필수 모집의 구매 대상 판정과 구매 시작 제한(D4, D5, D19, 설계서 9.5.5).
 *
 * <p>구매 대상은 담당자이거나, 참여자 직접 취소가 진행 중이거나 완료되지 않은 PAID 결제를 가진 참여자다.
 * 참여자 직접 취소의 결과별 처리:
 * <ul>
 * <li>진행 중·결과 미확정(PENDING): 주문 잠금 유지, 구매 시작 일시 제한</li>
 * <li>확정 실패(FAILED): 기존 결제가 유효하므로 주문 잠금 유지, 구매 대상 포함</li>
 * <li>전액 환불 완료(DONE): 주문 잠금 해제, 구매 대상 제외</li>
 * </ul>
 *
 * <p>구매 시작 이후에는 새 승인(D19)과 참여자 직접 취소(구매 시작 전만, D5)가 생기지 않고 진행 중인 것은 시작을 막으므로 판정이
 * 바뀌지 않는다. 확정 차액 환불로 결제가 전액 환불돼도 참여자 취소가 아니므로 구매 대상에서 빠지지 않는다. 그래서 별도 컬럼 없이
 * 결제와 환불 기록에서 계산한다.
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
		Set<Long> targets = new HashSet<>(payments(payments, cancels).keySet());
		targets.add(hostId);
		return targets;
	}

	/**
	 * 구매 대상 참여자의 결제(회원 ID → 결제). 참여자 직접 취소가 진행 중·완료가 아닌 PAID 결제다. 회원당 유효 결제는 하나뿐이고
	 * 참여자 취소가 완료된 결제는 제외되므로 회원마다 하나다(취소 후 다시 결제했으면 새 결제). 담당자는 결제가 없어 들어 있지 않다.
	 */
	public static Map<Long, Payment> payments(Collection<Payment> payments, Collection<PaymentCancel> cancels) {
		Set<Long> participantCancelled = cancels.stream()
				.filter(cancel -> cancel.getReasonType() == PaymentCancelReason.PARTICIPANT_CANCELLED
						&& (cancel.isPending() || cancel.isDone()))
				.map(cancel -> cancel.getPayment().getId()).collect(Collectors.toSet());
		Map<Long, Payment> targets = new HashMap<>();
		payments.stream()
				.filter(payment -> payment.getStatus() == PaymentStatus.PAID
						&& !participantCancelled.contains(payment.getId()))
				.forEach(payment -> targets.put(payment.getMember().getId(), payment));
		return targets;
	}

	/**
	 * 구매 시작을 일시 제한하는 사유. 승인 처리 중(CONFIRMING)이면 {@code PAYMENT_CONFIRMATION_IN_PROGRESS}, 참여자 직접 취소가
	 * 진행 중·미확정이면 {@code PAYMENT_REFUND_IN_PROGRESS}다. 결제창만 연 시도(READY)와 확정 실패는 막지 않는다.
	 */
	public static Optional<ErrorCode> purchaseStartBlocker(Collection<Payment> payments,
			Collection<PaymentCancel> cancels) {
		if (payments.stream().anyMatch(payment -> payment.getStatus() == PaymentStatus.CONFIRMING)) {
			return Optional.of(ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS);
		}
		if (cancels.stream().anyMatch(cancel -> cancel.getReasonType() == PaymentCancelReason.PARTICIPANT_CANCELLED
				&& cancel.isPending())) {
			return Optional.of(ErrorCode.PAYMENT_REFUND_IN_PROGRESS);
		}
		return Optional.empty();
	}

}
