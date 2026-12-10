package com.miri.backend.payment.domain;

/** 결제를 처리한 공급자. Fake로 만든 시도와 토스 테스트 결제를 구분한다(설계서 6.2 E9). */
public enum PaymentProvider {

	TOSS, FAKE

}
