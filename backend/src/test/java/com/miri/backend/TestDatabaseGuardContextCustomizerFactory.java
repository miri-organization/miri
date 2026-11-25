package com.miri.backend;

import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.flyway.autoconfigure.FlywayConnectionDetails;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.ContextConfigurationAttributes;
import org.springframework.test.context.ContextCustomizer;
import org.springframework.test.context.ContextCustomizerFactory;

/**
 * Prevents tests from connecting to a database other than the Testcontainers one through external configuration.
 * <p>
 * Connections created by test code are out of scope, for example an additional {@code @FlywayDataSource} bean or a
 * direct {@code SpringApplication.run} call that bypasses the Spring TestContext.
 */
public class TestDatabaseGuardContextCustomizerFactory implements ContextCustomizerFactory {

	// Only settings that select a connection. Others, such as hibernate.connection.isolation, remain allowed.
	private static final Set<String> JPA_CONNECTION_PROPERTIES = Set.of(
			"hibernate.connection.url",
			"hibernate.connection.username",
			"hibernate.connection.password",
			"hibernate.connection.driver_class",
			"hibernate.connection.provider_class",
			"hibernate.connection.datasource",
			"jakarta.persistence.jtaDataSource",
			"jakarta.persistence.nonJtaDataSource",
			"javax.persistence.jtaDataSource",
			"javax.persistence.nonJtaDataSource");

	private static final ContextCustomizer GUARD = (context, config) -> context.addBeanFactoryPostProcessor(factory -> {
		if (!hasBean(factory, DataSource.class) && !hasBean(factory, Flyway.class)) {
			return;
		}

		// Service connections are registered by now. Inspect types without creating DB beans.
		if (!hasContainerServiceConnection(factory, JdbcConnectionDetails.class)
				|| !hasContainerServiceConnection(factory, FlywayConnectionDetails.class)) {
			throw new IllegalStateException("Database tests require Testcontainers JDBC and Flyway service connections. "
					+ "Import TestcontainersConfiguration.");
		}

		rejectAlternativeDataSource(Binder.get(context.getEnvironment()));
	});

	@Override
	public ContextCustomizer createContextCustomizer(Class<?> testClass,
			List<ContextConfigurationAttributes> configAttributes) {
		return GUARD;
	}

	private static boolean hasBean(ConfigurableListableBeanFactory factory, Class<?> type) {
		return factory.getBeanNamesForType(type, true, false).length > 0;
	}

	private static boolean hasContainerServiceConnection(ConfigurableListableBeanFactory factory, Class<?> type) {
		String[] names = factory.getBeanNamesForType(type, true, false);
		// Spring Boot marks the bean definitions it registers for @ServiceConnection.
		return names.length == 1 && factory.containsBeanDefinition(names[0])
				&& Boolean.TRUE.equals(factory.getBeanDefinition(names[0]).getAttribute(ServiceConnection.class.getName()));
	}

	private static void rejectAlternativeDataSource(Binder binder) {
		// An alternate DataSource producer can use its own endpoint instead of the JDBC service connection.
		if (binder.bind("spring.datasource.jndi-name", String.class).isBound()
				|| binder.bind("spring.datasource.type", String.class).isBound()
				|| binder.bind("spring.datasource.hikari.data-source-class-name", String.class).isBound()
				|| binder.bind("spring.datasource.hikari.data-source-jndi", String.class).isBound()
				|| binder.bind("spring.datasource.hikari.data-source-properties", Bindable.mapOf(String.class, String.class))
						.isBound()
				|| hasJpaConnectionProperty(binder)) {
			throw new IllegalStateException("Database tests must use the Testcontainers service connection "
					+ "without an alternate DataSource configuration.");
		}
	}

	// Hibernate prefers these over the DataSource passed by Spring. Bind the same map that Spring Boot hands to Hibernate.
	private static boolean hasJpaConnectionProperty(Binder binder) {
		return binder.bind("spring.jpa.properties", Bindable.mapOf(String.class, String.class))
				.orElse(Map.of())
				.keySet()
				.stream()
				.anyMatch(key -> JPA_CONNECTION_PROPERTIES.contains(key)
						|| key.startsWith("jakarta.persistence.jdbc.")
						|| key.startsWith("javax.persistence.jdbc."));
	}
}
