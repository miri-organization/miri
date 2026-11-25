package com.miri.backend;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.mysql.MySQLContainer;

/**
 * DB가 필요한 테스트는 {@code @Import(TestcontainersConfiguration.class)}로 이 설정을 사용한다.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

	@Bean
	@ServiceConnection
	MySQLContainer mysqlContainer() {
		return new MySQLContainer("mysql:8.4.13")
				.withDatabaseName("miri_test")
				.withUsername("miri_test")
				.withPassword("miri_test");
	}

}
