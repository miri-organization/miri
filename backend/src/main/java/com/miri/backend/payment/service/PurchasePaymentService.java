package com.miri.backend.payment.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import org.springframework.stereotype.Service;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentPolicy;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.domain.PurchasePayments;
import com.miri.backend.payment.domain.PurchaseTargets;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.gateway.PaymentGateway;
import com.miri.backend.payment.repository.PaymentCancelRepository;
import com.miri.backend.payment.repository.PaymentRepository;
import com.miri.backend.payment.repository.SettlementRepository;
import com.miri.backend.recruitment.domain.Recruitment;

import lombok.RequiredArgsConstructor;

/**
 * 구매·모집 취소와 결제의 연계(D4, D7, D17, D20, 설계서 9.5.5~9.5.7). 구매·모집 서비스가 모집글 행을 잠근 같은 트랜잭션에서 호출한다.
 * 환불은 여기서 예약만 하고, 호출한 서비스가 커밋한 뒤 {@link RefundService}로 실행한다. 결제 필수가 아닌 모집에는 아무것도 하지
 * 않는다.
 */
@Service
@RequiredArgsConstructor
public class PurchasePaymentService {

	private final PaymentRepository paymentRepository;

	private final PaymentCancelRepository paymentCancelRepository;

	private final SettlementRepository settlementRepository;

	private final RefundService refundService;

	private final PaymentGateway paymentGateway;

	/** 구매 대상 판정. 결제 필수가 아니면 모든 참여자가 대상이다. */
	public PurchasePayments load(Recruitment recruitment) {
		if (!recruitment.isPaymentRequired()) {
			return PurchasePayments.notRequired();
		}
		List<Payment> payments = paymentRepository.findByRecruitmentIdOrderById(recruitment.getId());
		List<PaymentCancel> cancels = paymentCancelRepository.findByPaymentRecruitmentIdOrderById(recruitment.getId());
		return new PurchasePayments(true, PurchaseTargets.memberIds(recruitment.getHost().getId(), payments, cancels),
				PurchaseTargets.payments(payments, cancels));
	}

	/** 구매 시작 조건(D4): 결제를 마친 비담당 참여자가 한 명 이상. 담당자 주문은 세지 않는다(9.5.4). */
	public void requirePaidParticipants(PurchasePayments payments) {
		if (payments.paymentRequired() && payments.payments().isEmpty()) {
			throw new BusinessException(ErrorCode.NO_PAID_PARTICIPANTS);
		}
	}

	/**
	 * 구매 시작 시 미결제 참여자 품목을 실제 수량 0, 사유 "결제 미완료"로 기록한다(D4). 주문 이력은 지우지 않는다.
	 * 전량 미구매가 되므로 요청 금액은 자동 0원이고 수정할 수 없다.
	 */
	public void excludeUnpaid(PurchasePayments payments, List<Participation> participations) {
		if (!payments.paymentRequired()) {
			return;
		}
		for (Participation participation : participations) {
			if (!payments.isTarget(participation.getMember().getId())) {
				participation.recordPurchases(participation.getItems().stream()
						.map(item -> new Participation.ItemPurchase(item, 0, PaymentPolicy.UNPAID_SHORTAGE_REASON))
						.toList());
			}
		}
	}

	/** 제외 참여자의 품목은 수정할 수 없다(409 {@code PARTICIPATION_NOT_PAID}). */
	public void requireTarget(PurchasePayments payments, Participation owner) {
		if (!payments.isTarget(owner.getMember().getId())) {
			throw new BusinessException(ErrorCode.PARTICIPATION_NOT_PAID);
		}
	}

	/** 요청 금액 상한(D6): 결제 금액(아직 환불 예약하지 않은 금액)을 넘을 수 없다. 결제가 없는 참여자(제외자·담당자)는 검사하지 않는다. */
	public void requireWithinPaid(PurchasePayments payments, Participation participation, int requestedAmount) {
		payments.payment(participation.getMember().getId()).ifPresent(payment -> {
			if (requestedAmount > payment.refundableAmount()) {
				throw new BusinessException(ErrorCode.REQUESTED_AMOUNT_EXCEEDS_PAID);
			}
		});
	}

	/** 구매 확정 전 공급자 일치 확인. 상태를 바꾸기 전에 호출해 PG를 부를 수 없는 확정을 막는다(503). */
	public void requireProviderForConfirm(PurchasePayments payments) {
		requireSameProvider(payments.payments().values());
	}

	/**
	 * 구매 확정 시 차액 환불 예약과 정산 대기 생성(D7, D20, 설계서 8.4). 확정 트랜잭션에서 자동 0원을 저장한 뒤 호출한다.
	 * 참여자마다 {@code 결제 금액 = 정산 몫 + 차액 환불}을 함께 기록한다.
	 * <ul>
	 * <li>요청 금액 0: 전액 환불, 정산 몫 없음</li>
	 * <li>요청 금액 = 결제 금액: 정산 대기, 환불 없음</li>
	 * <li>그 사이: 부분 취소 가능하면 차액 환불 예약과 정산 대기, 불가능하면 PG를 부르지 않고 환불 실패 기록과 정산 보류</li>
	 * </ul>
	 *
	 * @return 커밋 뒤 실행할 환불 ID
	 */
	public List<Long> reserveOnConfirm(PurchasePayments payments, List<Participation> participations, Instant now) {
		List<Long> refunds = new ArrayList<>();
		for (Participation participation : participations) {
			Payment payment = payments.payments().get(participation.getMember().getId());
			if (payment == null) {
				continue;
			}
			Integer requested = participation.getRequestedAmount();
			if (requested == null) {
				throw new IllegalStateException("requested amount must be fixed before reserving refunds");
			}
			int paid = payment.refundableAmount();
			int difference = paid - requested;
			if (difference < 0) {
				throw new BusinessException(ErrorCode.REQUESTED_AMOUNT_EXCEEDS_PAID);
			}
			if (requested == 0) {
				refunds.add(paymentCancelRepository
						.save(PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, paid)).getId());
				continue;
			}
			if (difference > 0 && Boolean.FALSE.equals(payment.getPartialCancelable())) {
				paymentCancelRepository.save(
						PaymentCancel.rejectedPartialCancel(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, difference));
				Settlement settlement = Settlement.waiting(payment, requested);
				settlement.holdForRefundFailure(now);
				settlementRepository.save(settlement);
				continue;
			}
			if (difference > 0) {
				refunds.add(paymentCancelRepository
						.save(PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, difference))
						.getId());
			}
			settlementRepository.save(Settlement.waiting(payment, requested));
		}
		return refunds;
	}

	/** 모집 취소 전 공급자 일치 확인. 상태를 바꾸기 전에 호출한다(503). */
	public void requireProviderForCancel(Recruitment recruitment) {
		if (recruitment.isPaymentRequired()) {
			requireSameProvider(refundablePayments(recruitment));
		}
	}

	/**
	 * 모집 취소 시 유효 결제마다 남은 금액 전액 환불 예약(설계서 9.5.7). 진행 중인 참여자 직접 취소는 그대로 둔다(그 결제는 남은 금액이
	 * 없다). 그 취소가 나중에 확정 실패해 잔액이 다시 생기면 {@link RefundService}가 모집 취소 환불로 이어서 예약한다.
	 *
	 * @return 커밋 뒤 실행할 환불 ID
	 */
	public List<Long> reserveOnCancel(Recruitment recruitment) {
		if (!recruitment.isPaymentRequired()) {
			return List.of();
		}
		List<Long> refunds = new ArrayList<>();
		for (Payment payment : refundablePayments(recruitment)) {
			refundService.reserveRecruitmentCancelRefund(payment).ifPresent(refunds::add);
		}
		return refunds;
	}

	private List<Payment> refundablePayments(Recruitment recruitment) {
		return paymentRepository.findByRecruitmentIdAndStatusOrderById(recruitment.getId(), PaymentStatus.PAID).stream()
				.filter(payment -> payment.refundableAmount() > 0 || payment.hasPendingRefund()).toList();
	}

	private void requireSameProvider(Collection<Payment> payments) {
		if (payments.stream().anyMatch(payment -> payment.getProvider() != paymentGateway.provider())) {
			throw new BusinessException(ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		}
	}

}
