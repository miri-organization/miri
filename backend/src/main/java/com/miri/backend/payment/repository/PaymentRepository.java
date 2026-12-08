package com.miri.backend.payment.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentStatus;

public interface PaymentRepository extends JpaRepository<Payment, Long> {

	/** 시도 소유 확인을 겸한다. 다른 회원의 orderId는 찾지 않는다(404 PAYMENT_NOT_FOUND). */
	Optional<Payment> findByRecruitmentIdAndMemberIdAndOrderId(Long recruitmentId, Long memberId, String orderId);

	List<Payment> findByRecruitmentIdOrderById(Long recruitmentId);

	List<Payment> findByRecruitmentIdAndMemberIdOrderById(Long recruitmentId, Long memberId);

	/** 구매 시작·모집 취소 제한(D19, D21) 판정. {@code idx_payment_recruitment_status}를 쓴다. */
	boolean existsByRecruitmentIdAndStatus(Long recruitmentId, PaymentStatus status);

	/** 회원당 유효 결제(CONFIRMING 포함)는 하나뿐이라(uk_payment_active) CONFIRMING 건수가 곧 인원 수다. */
	long countByRecruitmentIdAndStatus(Long recruitmentId, PaymentStatus status);

	List<Payment> findByRecruitmentIdAndStatusOrderById(Long recruitmentId, PaymentStatus status);

	List<Payment> findByRecruitmentIdAndMemberIdAndStatusOrderById(Long recruitmentId, Long memberId,
			PaymentStatus status);

	/**
	 * 유효 결제(승인 처리 중이거나 환불 완료 금액 &lt; 결제 금액)가 있는지. V9 생성 컬럼 {@code active_member_id}와 같은 식이다.
	 * 주문 잠금(D5) 판정에 쓴다.
	 */
	@Query("""
			select count(p) > 0 from Payment p
			where p.recruitment.id = :recruitmentId and p.member.id = :memberId
			and (p.status = com.miri.backend.payment.domain.PaymentStatus.CONFIRMING
				or (p.status = com.miri.backend.payment.domain.PaymentStatus.PAID and p.refundedAmount < p.amount))
			""")
	boolean existsActive(Long recruitmentId, Long memberId);

}
