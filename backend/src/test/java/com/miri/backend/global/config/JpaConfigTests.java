package com.miri.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.TemporalAccessor;

import org.junit.jupiter.api.Test;

class JpaConfigTests {

	private final JpaConfig jpaConfig = new JpaConfig();

	@Test
	void providesAuditingTimeTruncatedToMicroseconds() {
		Clock clock = Clock.fixed(Instant.parse("2026-11-25T15:30:00.123456789Z"), ZoneOffset.UTC);

		TemporalAccessor now = jpaConfig.auditingDateTimeProvider(clock).getNow().orElseThrow();

		assertThat(now).isEqualTo(Instant.parse("2026-11-25T15:30:00.123456Z"));
	}

	@Test
	void usesUtcSystemClock() {
		assertThat(jpaConfig.clock()).isEqualTo(Clock.systemUTC());
	}

}
