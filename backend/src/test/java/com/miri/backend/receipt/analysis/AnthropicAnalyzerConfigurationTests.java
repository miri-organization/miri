package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Anthropic 분석기가 명시 설정과 필수 값이 모두 있을 때만 등록되는지 확인한다. DB와 실제 API 없이 설정 클래스만 띄운다. */
class AnthropicAnalyzerConfigurationTests {

	private static final String API_KEY = "sk-ant-test-stub-key-0000";

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(ReceiptAnalysisConfiguration.class);

	@Test
	void registersOnlyForExplicitAnthropicValueWithKeyAndModel() {
		runner
			.withPropertyValues("miri.receipt.analysis.analyzer=anthropic",
					"miri.receipt.analysis.anthropic.api-key=" + API_KEY,
					"miri.receipt.analysis.anthropic.model=claude-sonnet-5-5",
					"miri.receipt.analysis.anthropic.base-url=http://127.0.0.1:9")
			.run(context -> {
				assertThat(context).hasNotFailed().hasSingleBean(ReceiptImageAnalyzer.class);
				AnthropicReceiptImageAnalyzer analyzer = context.getBean(AnthropicReceiptImageAnalyzer.class);
				assertThat(analyzer.external()).isTrue();
				assertThat(analyzer.model()).isEqualTo("claude-sonnet-5-5");
			});
	}

	@Test
	void applicationYamlKeepsTheAnalyzerOffAndHasNoModelOrKey() {
		runner.withInitializer(new ConfigDataApplicationContextInitializer()).run(context -> {
			assertThat(context).hasNotFailed().doesNotHaveBean(ReceiptImageAnalyzer.class);
			AnthropicAnalyzerProperties settings = context.getBean(AnthropicAnalyzerProperties.class);
			assertThat(AnthropicAnalyzerProperties.hasText(settings.model())).isFalse();
			assertThat(AnthropicAnalyzerProperties.hasText(settings.apiKey())).isFalse();
			assertThat(settings.effort()).isEqualTo(AnthropicAnalyzerProperties.Effort.LOW);
		});
	}

	@Test
	void failsToStartWithoutKeyOrModel() {
		runner.withPropertyValues("miri.receipt.analysis.analyzer=anthropic",
				"miri.receipt.analysis.anthropic.model=claude-sonnet-5-5")
			.run(context -> assertThat(context).hasFailed());
		runner.withPropertyValues("miri.receipt.analysis.analyzer=anthropic",
				"miri.receipt.analysis.anthropic.api-key=" + API_KEY)
			.run(context -> {
				assertThat(context).hasFailed();
				assertThat(context.getStartupFailure()).rootCause().message().doesNotContain(API_KEY);
			});
	}

}
