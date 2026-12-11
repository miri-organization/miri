package com.miri.backend.receipt.service;

import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.miri.backend.payment.domain.PurchasePayments;
import com.miri.backend.payment.service.PurchasePaymentService;
import com.miri.backend.recruitment.domain.Recruitment;

import lombok.RequiredArgsConstructor;

/** 구매 시트와 같은 결제 대상 판정을 재사용한다. */
@Component
@RequiredArgsConstructor
class PaymentComparisonTargets implements ComparisonTargets {

	private final PurchasePaymentService purchasePaymentService;

	@Override
	public Optional<Set<Long>> purchaseTargetMemberIds(Recruitment recruitment) {
		PurchasePayments payments = purchasePaymentService.load(recruitment);
		return payments.paymentRequired() ? Optional.of(payments.targetMemberIds()) : Optional.empty();
	}

}
