package com.miri.backend.payment.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentProvider;
import com.miri.backend.payment.domain.PaymentStatus;

/**
 * 내 결제 상태(A4). 테스트 결제이며 실제 돈이 이동하지 않는다({@code testMode}). PG 오류 코드와 결제 키는 응답하지 않는다.
 * 정산 상태는 Task 9-4에서 추가한다.
 *
 * @param orderLocked 유효 결제(승인 처리 중이거나 환불 완료 금액 &lt; 결제 금액)가 있어 주문을 바꿀 수 없는지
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
		@Nullable Instant approvedAt) {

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
		return new MyPaymentResponse(false, true, State.NOT_REQUIRED, null, null, null, 0, 0, false, null);
	}

	/** 회원의 결제 시도 전체(오래된 순)로 현재 상태를 계산한다. */
	public static MyPaymentResponse of(List<Payment> attempts) {
		Payment active = attempts.stream().filter(Payment::isActive).reduce((first, second) -> second).orElse(null);
		if (active != null) {
			return from(active, state(active), true);
		}
		Payment refunded = attempts.stream()
				.filter(payment -> payment.getStatus() == PaymentStatus.PAID).reduce((first, second) -> second)
				.orElse(null);
		if (refunded != null) {
			return from(refunded, State.REFUNDED, false);
		}
		return new MyPaymentResponse(true, true, State.UNPAID, null, null, null, 0, 0, false, null);
	}

	private static State state(Payment payment) {
		if (payment.getStatus() == PaymentStatus.CONFIRMING) {
			return State.CONFIRMING;
		}
		if (payment.hasPendingRefund()) {
			return State.REFUND_PENDING;
		}
		return payment.getRefundedAmount() > 0 ? State.PARTIALLY_REFUNDED : State.PAID;
	}

	private static MyPaymentResponse from(Payment payment, State state, boolean orderLocked) {
		return new MyPaymentResponse(true, true, state, payment.getProvider(), payment.getOrderId(), payment.getAmount(),
				payment.getRefundedAmount(), payment.getRefundReservedAmount() - payment.getRefundedAmount(),
				orderLocked, payment.getApprovedAt());
	}

}
