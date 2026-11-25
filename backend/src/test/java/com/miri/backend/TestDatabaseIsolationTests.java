package com.miri.backend;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestContextManager;

class TestDatabaseIsolationTests {

	@Test
	void rejectsDatabaseConfigurationWhenServiceConnectionIsMissing() {
		var context = new TestContextManager(WithoutServiceConnection.class).getTestContext();

		assertThatThrownBy(context::getApplicationContext)
				.hasRootCauseInstanceOf(IllegalStateException.class)
				.hasRootCauseMessage("Database tests require Testcontainers JDBC and Flyway service connections. "
						+ "Import TestcontainersConfiguration.");
	}

	@ParameterizedTest
	@ValueSource(classes = { WithHibernateConnectionUrl.class, WithJakartaJdbcUrl.class, WithJavaxJdbcUrl.class })
	void rejectsJpaConnectionPropertyEvenWithServiceConnection(Class<?> testClass) {
		var context = new TestContextManager(testClass).getTestContext();

		assertThatThrownBy(context::getApplicationContext)
				.hasRootCauseInstanceOf(IllegalStateException.class)
				.hasRootCauseMessage("Database tests must use the Testcontainers service connection "
						+ "without an alternate DataSource configuration.")
				.rootCause()
				.satisfies(cause -> assertThat(cause.getStackTrace()[0].getClassName())
						.isEqualTo(TestDatabaseGuardContextCustomizerFactory.class.getName()));
	}

	@SpringBootTest(properties = {
			"spring.datasource.url=jdbc:mysql://127.0.0.1:1/guard_test",
			"spring.flyway.url=jdbc:mysql://127.0.0.1:1/guard_test"
	})
	static class WithoutServiceConnection {
	}

	@SpringBootTest(properties = "spring.jpa.properties.hibernate.connection.url=jdbc:mysql://127.0.0.1:1/guard_test")
	@Import(TestcontainersConfiguration.class)
	static class WithHibernateConnectionUrl {
	}

	@SpringBootTest(properties = "spring.jpa.properties.jakarta.persistence.jdbc.url=jdbc:mysql://127.0.0.1:1/guard_test")
	@Import(TestcontainersConfiguration.class)
	static class WithJakartaJdbcUrl {
	}

	@SpringBootTest(properties = "spring.jpa.properties.javax.persistence.jdbc.url=jdbc:mysql://127.0.0.1:1/guard_test")
	@Import(TestcontainersConfiguration.class)
	static class WithJavaxJdbcUrl {
	}
}
