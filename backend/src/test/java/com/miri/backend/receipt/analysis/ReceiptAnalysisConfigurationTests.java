package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import com.miri.backend.receipt.analysis.FakeReceiptImageAnalyzer.Scenario;

/** Fake가 명시적 설정 없이는 등록되지 않는지 확인한다. DB 없이 설정 클래스만 띄운다. */
class ReceiptAnalysisConfigurationTests {

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withUserConfiguration(ReceiptAnalysisConfiguration.class);

	@Test
	void registersNoAnalyzerWithoutExplicitSetting() {
		runner.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReceiptImageAnalyzer.class));
	}

	@Test
	void applicationYamlDoesNotEnableFakeInDefaultOrLocalProfile() {
		runner.withInitializer(new ConfigDataApplicationContextInitializer()).run(context -> {
			assertThat(context).hasNotFailed().doesNotHaveBean(ReceiptImageAnalyzer.class);
			assertThat(context.getEnvironment().containsProperty(ReceiptAnalysisConfiguration.ANALYZER_PROPERTY))
				.isFalse();
		});
		runner.withInitializer(new ConfigDataApplicationContextInitializer())
			.withPropertyValues("spring.profiles.active=local")
			.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReceiptImageAnalyzer.class));
	}

	@Test
	void registersFakeOnlyForExplicitFakeValue() {
		runner.withPropertyValues("miri.receipt.analysis.analyzer=fake").run(context -> {
			assertThat(context).hasSingleBean(ReceiptImageAnalyzer.class);
			assertThat(context.getBean(FakeReceiptImageAnalyzer.class).scenario()).isEqualTo(Scenario.NORMAL);
		});
		for (String other : new String[] {"external", "", "true", "fake-default"}) {
			runner.withPropertyValues("miri.receipt.analysis.analyzer=" + other)
				.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ReceiptImageAnalyzer.class));
		}
	}

	@Test
	void selectsConfiguredScenario() {
		runner.withPropertyValues("miri.receipt.analysis.analyzer=fake", "miri.receipt.analysis.fake-scenario=TIMEOUT")
			.run(context -> assertThat(context.getBean(FakeReceiptImageAnalyzer.class).scenario())
				.isEqualTo(Scenario.TIMEOUT));
		runner.withPropertyValues("miri.receipt.analysis.analyzer=fake", "miri.receipt.analysis.fake-scenario=MISSING")
			.run(context -> assertThat(context).hasFailed());
	}

}
