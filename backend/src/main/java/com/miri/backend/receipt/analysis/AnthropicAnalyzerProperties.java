package com.miri.backend.receipt.analysis;

import java.net.URI;
import java.time.Duration;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Anthropic Claude 분석기 설정(Task 8-7). {@code miri.receipt.analysis.analyzer=anthropic}일 때만 쓴다.
 *
 * <p>모델명과 API 키는 기본값을 두지 않는다. 최종 공급자·모델이 확정되지 않았으므로 코드에 고정하지 않고 실행 환경에서
 * 넣는다. 분석기를 켰는데 둘 중 하나가 비어 있으면 기동을 막는다({@link AnthropicReceiptImageAnalyzer#create}).
 *
 * @param apiKey Anthropic API 키. 로그·예외 메시지에 남기지 않는다
 * @param model 모델 ID(예: {@code claude-sonnet-5-5}). 기본값 없음
 * @param baseUrl API 호스트. 비우면 SDK 기본값({@code https://api.anthropic.com})을 쓴다. 테스트는 로컬 스텁을 넣는다
 * @param timeout 호출 한 번의 전체 제한(계약서 §5 전송 전체 제한 30초). Worker 실행 만료보다 짧아야 한다
 * @param maxTokens 응답 최대 토큰. 사고 토큰도 이 한도에 포함된다
 * @param effort 사고·응답 노력 수준. 비우면 요청에 넣지 않고 모델 기본값을 쓴다
 */
@ConfigurationProperties("miri.receipt.analysis.anthropic")
public record AnthropicAnalyzerProperties(@Nullable String apiKey, @Nullable String model, @Nullable URI baseUrl,
		@DefaultValue("30s") Duration timeout, @DefaultValue("16000") long maxTokens, @Nullable Effort effort) {

	/** 비스트리밍 요청이 SDK의 HTTP 제한 안에 들도록 둔 상한. */
	static final long MAX_TOKENS_LIMIT = 32_000;

	public AnthropicAnalyzerProperties {
		if (timeout == null || timeout.isZero() || timeout.isNegative() || maxTokens < 1
				|| maxTokens > MAX_TOKENS_LIMIT) {
			throw new IllegalArgumentException("Invalid Anthropic receipt analyzer settings");
		}
	}

	/** API 키가 로그나 예외 메시지에 찍히지 않게 한다. */
	@Override
	public String toString() {
		return "AnthropicAnalyzerProperties[apiKey=" + (hasText(apiKey) ? "***" : "unset") + ", model=" + model
				+ ", baseUrl=" + baseUrl + ", timeout=" + timeout + ", maxTokens=" + maxTokens + ", effort=" + effort
				+ "]";
	}

	static boolean hasText(@Nullable String value) {
		return value != null && !value.isBlank();
	}

	/** {@code output_config.effort} 값. */
	public enum Effort {
		LOW,
		MEDIUM,
		HIGH,
		XHIGH,
		MAX
	}

}
