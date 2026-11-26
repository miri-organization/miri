package com.miri.backend.member.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.TimeZone;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.mysql.MySQLContainer;

import jakarta.persistence.EntityManager;

/**
 * 개발 환경처럼 JVM과 MySQL이 모두 Asia/Seoul일 때도 UTC로 저장되는지 확인한다.
 * 애플리케이션 전체 설정을 사용하므로 JpaConfig가 별도 import 없이 적용되는지도 함께 확인한다.
 */
@SpringBootTest
@Transactional
class UtcStorageInSeoulTimeZoneTests {

	private static final Instant NOW = Instant.parse("2026-11-25T15:30:00.123456789Z");

	private static final Instant STORED = Instant.parse("2026-11-25T15:30:00.123456Z");

	private static TimeZone originalTimeZone;

	@TestBean
	private Clock clock;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	static Clock clock() {
		return Clock.fixed(NOW, ZoneOffset.UTC);
	}

	@BeforeAll
	static void useSeoulTimeZone() {
		originalTimeZone = TimeZone.getDefault();
		TimeZone.setDefault(TimeZone.getTimeZone("Asia/Seoul"));
	}

	@AfterAll
	static void restoreTimeZone() {
		TimeZone.setDefault(originalTimeZone);
	}

	@Test
	void storesAndReadsInstantAsUtc() {
		assertThat(ZoneId.systemDefault()).isEqualTo(ZoneId.of("Asia/Seoul"));
		assertThat(jdbcTemplate.queryForObject("SELECT TIMESTAMPDIFF(HOUR, UTC_TIMESTAMP(), NOW())", Integer.class))
				.isEqualTo(9);

		Member member = Member.create("kim@example.com", "kim");
		entityManager.persist(member);
		entityManager.flush();
		entityManager.clear();

		assertThat(member.getCreatedAt()).isEqualTo(STORED);
		assertThat(jdbcTemplate.queryForObject("SELECT CAST(created_at AS CHAR) FROM member WHERE id = ?",
				String.class, member.getId())).isEqualTo("2026-11-25 15:30:00.123456");
		assertThat(entityManager.find(Member.class, member.getId()).getCreatedAt()).isEqualTo(STORED);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class SeoulMySqlConfiguration {

		@Bean
		@ServiceConnection
		MySQLContainer mysqlContainer() {
			return new MySQLContainer("mysql:8.4.13")
					.withDatabaseName("miri_test")
					.withUsername("miri_test")
					.withPassword("miri_test")
					.withEnv("TZ", "Asia/Seoul");
		}

	}

}
