package com.miri.backend.payment.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

	/** 시도 소유 확인을 겸한다. 다른 회원의 orderId는 찾지 않는다(404 PAYMENT_NOT_FOUND). */
	Optional<Payment> findByRecruitmentIdAndMemberIdAndOrderId(Long recruitmentId, Long memberId, String orderId);

	List<Payment> findByRecruitmentIdOrderById(Long recruitmentId);

	List<Payment> findByRecruitmentIdAndMemberIdOrderById(Long recruitmentId, Long memberId);

	/** 구매 시작·모집 취소 제한(D19, D21) 판정. {@code idx_payment_recruitment_status}를 쓴다. */
	boolean existsByRecruitmentIdAndStatus(Long recruitmentId, PaymentStatus status);

}
