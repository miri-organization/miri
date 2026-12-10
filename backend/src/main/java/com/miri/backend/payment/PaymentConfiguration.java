package com.miri.backend.payment;

import java.time.Clock;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.PaymentGateway;
import com.miri.backend.payment.gateway.TossPaymentGateway;

import tools.jackson.databind.json.JsonMapper;

/**
 * 결제 공급자 선택(D11, D12). 기본은 PG를 호출하지 않는 Fake이며, 자동 테스트는 이 기본값으로 실제 토스 API를 부르지 않는다.
 * 시연은 {@code MIRI_PAYMENT_PROVIDER=toss}와 테스트 시크릿 키로 실행한다.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfiguration {

	@Bean
	@ConditionalOnProperty(name = "miri.payment.provider", havingValue = "toss")
	PaymentGateway tossPaymentGateway(PaymentProperties properties, JsonMapper jsonMapper) {
		// RestClient 자동 구성 모듈에 의존하지 않고 직접 만든다. 요청·응답 본문은 JSON 문자열로 다룬다.
		return TossPaymentGateway.create(properties.toss(), RestClient.builder(), jsonMapper);
	}

	@Bean
	@ConditionalOnProperty(name = "miri.payment.provider", havingValue = "fake", matchIfMissing = true)
	FakePaymentGateway fakePaymentGateway(Clock clock) {
		return new FakePaymentGateway(clock);
	}

}
