package com.miri.backend.payment.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.payment.domain.Settlement;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {

	List<Settlement> findByRecruitmentIdOrderById(Long recruitmentId);

	Optional<Settlement> findByPaymentId(Long paymentId);

}
