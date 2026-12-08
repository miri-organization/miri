package com.miri.backend.payment;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 결제 설정(결제 정책 2장). Task 9-1은 결제 필수 모집 여부만 쓴다. PG 공급자와 시크릿 키는 9-2에서 추가한다.
 *
 * @param enabled 새 모집을 결제 필수로 만들지. 모집 생성 시점의 값이 {@code recruitment.payment_required}에 고정된다
 */
@ConfigurationProperties("miri.payment")
public record PaymentProperties(boolean enabled) {
}
