package com.miri.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

class PasswordEncoderTests {

	private static final String RAW_PASSWORD = "correct-password";

	private final PasswordEncoder passwordEncoder = new SecurityConfig().passwordEncoder();

	@Test
	void hashesWithBcryptThroughDelegatingEncoder() {
		String hash = passwordEncoder.encode(RAW_PASSWORD);

		assertThat(passwordEncoder).isInstanceOf(DelegatingPasswordEncoder.class);
		assertThat(hash).startsWith("{bcrypt}$2a$10$").doesNotContain(RAW_PASSWORD);
	}

	@Test
	void matchesOnlyCorrectPassword() {
		String hash = passwordEncoder.encode(RAW_PASSWORD);

		assertThat(passwordEncoder.matches(RAW_PASSWORD, hash)).isTrue();
		assertThat(passwordEncoder.matches("wrong-password", hash)).isFalse();
	}

	@Test
	void usesDifferentSaltForSamePassword() {
		assertThat(passwordEncoder.encode(RAW_PASSWORD)).isNotEqualTo(passwordEncoder.encode(RAW_PASSWORD));
	}

}
