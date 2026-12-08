package com.miri.backend.payment.gateway;

import java.util.UUID;

import com.miri.backend.payment.domain.PaymentProvider;

/**
 * 결제 공급자(설계서 2.4). 토스 테스트 API와 자동 테스트용 Fake가 같은 계약을 쓴다.
 *
 * <p>구현은 DB에 접근하지 않으며, 호출자는 DB 트랜잭션과 행 잠금 밖에서만 호출한다(결제 정책 7장).
 */
public interface PaymentGateway {

	PaymentProvider provider();

	/**
	 * 결제 승인. 같은 결제의 재요청에는 반드시 같은 멱등키를 넘긴다.
	 */
	ConfirmResult confirm(String paymentKey, String orderId, int amount, UUID idempotencyKey);

	/** 주문번호로 결제를 조회한다. 승인 결과 미확정의 복구에 쓴다. */
	LookupResult findByOrderId(String orderId);

	/**
	 * 결제 취소(전액 또는 부분). 같은 환불의 재요청에는 반드시 같은 멱등키를 넘긴다. 금액은 서버가 정한 값이다.
	 */
	CancelResult cancel(String paymentKey, int cancelAmount, String cancelReason, UUID idempotencyKey);

	/** 결제 키로 결제를 조회한다. 환불 결과 미확정의 확인에 쓴다. */
	LookupResult findByPaymentKey(String paymentKey);

}
