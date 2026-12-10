package com.miri.backend.payment.dto;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentProvider;

/**
 * 결제 준비 결과(A1). 프론트는 이 값으로 토스 결제창을 연다. 금액은 서버가 주문 스냅샷으로 계산했다.
 *
 * @param customerKey 회원 식별자를 PG에 보내지 않도록 비회원 방식({@code ANONYMOUS})을 쓴다
 */
public record PreparePaymentResponse(String orderId, int amount, String orderName, String customerKey,
		PaymentProvider provider, boolean testMode) {

	public static final String ANONYMOUS = "ANONYMOUS";

	private static final int MAX_ORDER_NAME_LENGTH = 100;

	public static PreparePaymentResponse of(Payment payment, String recruitmentTitle) {
		String orderName = "MIRI " + recruitmentTitle;
		if (orderName.length() > MAX_ORDER_NAME_LENGTH) {
			orderName = orderName.substring(0, MAX_ORDER_NAME_LENGTH);
		}
		return new PreparePaymentResponse(payment.getOrderId(), payment.getAmount(), orderName, ANONYMOUS,
				payment.getProvider(), true);
	}

}
