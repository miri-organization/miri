package com.miri.backend.receipt.analysis;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 분석기 빈 등록.
 *
 * <p>Fake는 {@code miri.receipt.analysis.analyzer=fake}를 명시했을 때만 등록한다. 기본 설정({@code application.yaml})에는
 * 이 값이 없으므로 운영 배포에서는 분석기 빈이 생기지 않는다. 실제 분석기가 없을 때 Fake로 대체하는 기본 경로를 두지
 * 않는다. Task 8-7의 외부 어댑터는 같은 속성의 다른 값으로 등록한다. 시나리오는
 * {@code miri.receipt.analysis.fake-scenario}로 고르며 기본값은 {@code NORMAL}이다.
 */
@Configuration(proxyBeanMethods = false)
public class ReceiptAnalysisConfiguration {

	static final String ANALYZER_PROPERTY = "miri.receipt.analysis.analyzer";

	@Bean
	@ConditionalOnProperty(name = ANALYZER_PROPERTY, havingValue = "fake")
	FakeReceiptImageAnalyzer fakeReceiptImageAnalyzer(
			@Value("${miri.receipt.analysis.fake-scenario:NORMAL}") FakeReceiptImageAnalyzer.Scenario scenario) {
		return new FakeReceiptImageAnalyzer(scenario);
	}

}
