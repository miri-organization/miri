package com.miri.backend.payment.service;

import org.springframework.stereotype.Component;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentCancelStatus;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.repository.PaymentCancelRepository;
import com.miri.backend.payment.repository.PaymentRepository;
import com.miri.backend.recruitment.domain.Recruitment;

import lombok.RequiredArgsConstructor;

/**
 * 결제 상태에 따른 기존 행위 제한(D5, D19, D21). 주문·구매·모집 서비스가 모집글 행을 잠근 같은 트랜잭션에서 한 줄로 호출한다.
 * 결제 필수가 아닌 모집에는 아무것도 하지 않으므로 기존 동작이 그대로다.
 *
 * <p>승인 선점(READY → CONFIRMING)도 같은 모집글 행 잠금 안에서 일어나므로, 승인과 구매 시작·모집 취소는 어느 순서로 와도 둘 다
 * 성공하지 않는다. 결제창만 연 시도(READY)는 아무것도 막지 않는다.
 */
@Component
@RequiredArgsConstructor
public class PaymentGuard {

	private final PaymentRepository paymentRepository;

	private final PaymentCancelRepository paymentCancelRepository;

	/** 내 주문 교체·철회. 승인 처리 중이거나 환불 완료 전의 유효 결제가 있으면 409 {@code ORDER_LOCKED_BY_PAYMENT}. */
	public void requireOrderChangeAllowed(Recruitment recruitment, Long memberId) {
		if (recruitment.isPaymentRequired() && paymentRepository.existsActive(recruitment.getId(), memberId)) {
			throw new BusinessException(ErrorCode.ORDER_LOCKED_BY_PAYMENT);
		}
	}

	/** 구매 시작. 승인 처리 중이거나 참여자 직접 취소가 미확정이면 일시 제한한다. 미결제 제외(D4)는 Task 9-3이다. */
	public void requirePurchaseStartAllowed(Recruitment recruitment) {
		if (!recruitment.isPaymentRequired()) {
			return;
		}
		requireNoConfirming(recruitment);
		if (paymentCancelRepository.existsByPaymentRecruitmentIdAndReasonTypeAndStatus(recruitment.getId(),
				PaymentCancelReason.PARTICIPANT_CANCELLED, PaymentCancelStatus.PENDING)) {
			throw new BusinessException(ErrorCode.PAYMENT_REFUND_IN_PROGRESS);
		}
	}

	/** 모집 취소. 승인 처리 중인 시도가 있으면 일시 제한한다(D21). 취소 시 환불은 Task 9-3이다. */
	public void requireCancelAllowed(Recruitment recruitment) {
		if (recruitment.isPaymentRequired()) {
			requireNoConfirming(recruitment);
		}
	}

	/** 409 문구에 확인 중 인원 수를 넣어 담당자가 재동기화(A10)하도록 안내한다(설계서 9.6). */
	private void requireNoConfirming(Recruitment recruitment) {
		long confirming = paymentRepository.countByRecruitmentIdAndStatus(recruitment.getId(), PaymentStatus.CONFIRMING);
		if (confirming > 0) {
			throw new BusinessException(ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS,
					"결제 승인을 확인하고 있는 참여자가 %d명 있습니다. 결제 상태를 다시 확인해 주세요.".formatted(confirming));
		}
	}

}
