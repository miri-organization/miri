package com.miri.backend.payment.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.payment.domain.PaymentCancel;

public interface PaymentCancelRepository extends JpaRepository<PaymentCancel, Long> {

	List<PaymentCancel> findByPaymentRecruitmentIdOrderById(Long recruitmentId);

	List<PaymentCancel> findByPaymentIdOrderById(Long paymentId);

}
