package com.miri.backend.payment.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentCancelStatus;

public interface PaymentCancelRepository extends JpaRepository<PaymentCancel, Long> {

	List<PaymentCancel> findByPaymentRecruitmentIdOrderById(Long recruitmentId);

	List<PaymentCancel> findByPaymentIdOrderById(Long paymentId);

	List<PaymentCancel> findByPaymentRecruitmentIdAndPaymentMemberIdOrderById(Long recruitmentId, Long memberId);

	List<PaymentCancel> findByPaymentRecruitmentIdAndStatusOrderById(Long recruitmentId, PaymentCancelStatus status);

	/** 같은 결제에 같은 사유의 진행 중·완료 환불이 있는지(V9 {@code uk_payment_cancel_reason} 사전 확인). */
	boolean existsByPaymentIdAndReasonTypeAndStatusIn(Long paymentId, PaymentCancelReason reasonType,
			Collection<PaymentCancelStatus> statuses);

	/** 참여자 직접 취소가 진행 중·미확정인지(구매 시작 일시 제한). */
	boolean existsByPaymentRecruitmentIdAndReasonTypeAndStatus(Long recruitmentId, PaymentCancelReason reasonType,
			PaymentCancelStatus status);

}
