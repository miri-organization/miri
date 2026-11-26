package com.miri.backend.global.security;

import java.time.Duration;

import org.springframework.security.core.AuthenticationException;

import lombok.Getter;

@Getter
public class LoginLimitExceededException extends AuthenticationException {

	private final Duration retryAfter;

	public LoginLimitExceededException(Duration retryAfter) {
		super("Login attempt limit exceeded");
		this.retryAfter = retryAfter;
	}

}
