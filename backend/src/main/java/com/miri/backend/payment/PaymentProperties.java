package com.miri.backend.payment;

import java.net.URI;
import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.miri.backend.payment.domain.PaymentProvider;

/**
 * 결제 설정(결제 정책 2·7장).
 *
 * @param enabled 새 모집을 결제 필수로 만들지. 모집 생성 시점의 값이 {@code recruitment.payment_required}에 고정된다
 * @param provider 결제 공급자. 기본은 PG를 호출하지 않는 {@code FAKE}이고, 시연은 {@code TOSS}로 실행한다
 * @param toss 토스페이먼츠 테스트 API 설정. {@code TOSS}일 때만 쓴다
 */
@ConfigurationProperties("miri.payment")
public record PaymentProperties(boolean enabled, @DefaultValue("FAKE") PaymentProvider provider,
		@DefaultValue Toss toss) {

	/**
	 * @param baseUrl 토스페이먼츠 API 호스트(PoC U1 확인)
	 * @param secretKey 테스트 시크릿 키. {@code test_sk_}로 시작해야 하며 로그·응답에 남기지 않는다
	 * @param connectTimeout 연결 제한(공식 권장값 없음, 팀 결정 5초, D16)
	 * @param readTimeout 읽기 제한(공식 권장 60초, D16)
	 */
	public record Toss(@DefaultValue("https://api.tosspayments.com") URI baseUrl, @Nullable String secretKey,
			@DefaultValue("5s") Duration connectTimeout, @DefaultValue("60s") Duration readTimeout) {

		/** 시크릿 키가 로그나 예외 메시지에 찍히지 않게 한다. */
		@Override
		public String toString() {
			return "Toss[baseUrl=" + baseUrl + ", secretKey=" + (secretKey == null || secretKey.isBlank() ? "unset" : "***")
					+ ", connectTimeout=" + connectTimeout + ", readTimeout=" + readTimeout + "]";
		}

	}

}
