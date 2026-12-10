package com.miri.backend.payment.dto;

import java.time.Instant;
import java.util.List;
import java.util.function.Function;

import org.jspecify.annotations.Nullable;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelStatus;
import com.miri.backend.payment.domain.PaymentProvider;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.domain.SettlementHoldReason;
import com.miri.backend.payment.domain.SettlementStatus;

/**
 * 내 결제 상태(A4). 테스트 결제이며 실제 돈이 이동하지 않는다({@code testMode}). PG 오류 코드와 결제 키는 응답하지 않는다.
 *
 * @param orderLocked 유효 결제(승인 처리 중이거나 환불 완료 금액 &lt; 결제 금액)가 있어 주문을 바꿀 수 없는지
 * @param refundFailed 이 결제의 가장 최근 환불 요청이 확정 실패로 끝났는지(결제 취소 실패·환불 실패 표시)
 * @param settlement 구매 확정으로 생긴 모의 정산 몫. 없으면 null
 */
public record MyPaymentResponse(
		boolean paymentRequired,
		boolean testMode,
		State state,
		@Nullable PaymentProvider provider,
		@Nullable String orderId,
		@Nullable Integer amount,
		int refundedAmount,
		int refundPendingAmount,
		boolean orderLocked,
		@Nullable Instant approvedAt,
		boolean refundFailed,
		@Nullable SettlementView settlement) {

	/**
	 * 모의 정산 몫(실제 지급 없음).
	 *
	 * @param receivedAt 참여자가 수령을 처음 확인한 시각(A7). 확인 전이면 null. 환불 상태와 독립이다
	 * @param issueReason 본인이 신고한 미수령 사유(A8). 수령 확인으로 보류가 풀리면 null
	 */
	public record SettlementView(SettlementStatus status, int amount, @Nullable SettlementHoldReason holdReason,
			@Nullable Instant receivedAt, @Nullable String issueReason) {

		public static @Nullable SettlementView of(@Nullable Settlement settlement) {
			return settlement == null ? null
					: new SettlementView(settlement.getStatus(), settlement.getAmount(), settlement.getHoldReason(),
							settlement.getReceivedAt(), settlement.getIssueReason());
		}

	}

	/** 화면 표시 상태(설계서 5.4). */
	public enum State {
		/** 결제 필수가 아닌 모집이거나 담당자 본인. */
		NOT_REQUIRED,
		/** 유효 결제 없음(결제창만 열었거나 실패한 시도 포함). */
		UNPAID,
		/** 승인 처리 중이거나 결과 미확정. */
		CONFIRMING,
		PAID,
		REFUND_PENDING,
		PARTIALLY_REFUNDED,
		REFUNDED
	}

	public static MyPaymentResponse notRequired() {
		return new MyPaymentResponse(false, true, State.NOT_REQUIRED, null, null, null, 0, 0, false, null, false, null);
	}

	/** 회원의 결제 시도 전체(오래된 순)로 현재 상태를 계산한다. 환불·정산 정보 없이 결제 상태만 필요할 때 쓴다. */
	public static MyPaymentResponse of(List<Payment> attempts) {
		return of(attempts, List.of(), payment -> null);
	}

	/**
	 * 회원의 결제 시도 전체(오래된 순), 그 시도들의 환불 거래, 결제별 정산 몫으로 현재 상태를 계산한다.
	 */
	public static MyPaymentResponse of(List<Payment> attempts, List<PaymentCancel> cancels,
			Function<Payment, @Nullable Settlement> settlements) {
		Payment shown = shown(attempts);
		if (shown == null) {
			return new MyPaymentResponse(true, true, State.UNPAID, null, null, null, 0, 0, false, null, false, null);
		}
		boolean refundFailed = cancels.stream()
				.filter(cancel -> cancel.getPayment().getId().equals(shown.getId()))
				.reduce((first, second) -> second)
				.map(cancel -> cancel.getStatus() == PaymentCancelStatus.FAILED).orElse(false);
		State state = shown.isActive() ? state(shown) : State.REFUNDED;
		return new MyPaymentResponse(true, true, state, shown.getProvider(), shown.getOrderId(), shown.getAmount(),
				shown.getRefundedAmount(), shown.getRefundReservedAmount() - shown.getRefundedAmount(),
				shown.isActive(), shown.getApprovedAt(), refundFailed, SettlementView.of(settlements.apply(shown)));
	}

	/** 화면에 보일 결제: 유효 결제가 있으면 그것, 없으면 가장 최근의 결제 완료(전액 환불) 시도. */
	public static @Nullable Payment shown(List<Payment> attempts) {
		Payment active = attempts.stream().filter(Payment::isActive).reduce((first, second) -> second).orElse(null);
		if (active != null) {
			return active;
		}
		return attempts.stream().filter(payment -> payment.getStatus() == PaymentStatus.PAID)
				.reduce((first, second) -> second).orElse(null);
	}

	/** 유효 결제의 표시 상태. */
	public static State state(Payment payment) {
		if (payment.getStatus() == PaymentStatus.CONFIRMING) {
			return State.CONFIRMING;
		}
		if (payment.hasPendingRefund()) {
			return State.REFUND_PENDING;
		}
		return payment.getRefundedAmount() > 0 ? State.PARTIALLY_REFUNDED : State.PAID;
	}

}
