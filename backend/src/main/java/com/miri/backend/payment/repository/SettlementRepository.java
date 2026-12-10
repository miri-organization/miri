package com.miri.backend.payment.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.payment.domain.Settlement;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

	/** 정산의 모집은 결제에서 도출한다(정산에 모집 컬럼 없음). {@code idx_payment_recruitment_status}로 결제를 찾는다. */
	List<Settlement> findByPaymentRecruitmentIdOrderById(Long recruitmentId);

	Optional<Settlement> findByPaymentId(Long paymentId);

	/** 본인 정산 몫. 회원당 구매 대상 결제는 하나뿐이라 많아야 하나다. */
	Optional<Settlement> findByPaymentRecruitmentIdAndPaymentMemberId(Long recruitmentId, Long memberId);

}
