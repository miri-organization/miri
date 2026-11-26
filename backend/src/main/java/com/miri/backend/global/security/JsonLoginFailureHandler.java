package com.miri.backend.global.security;

import java.io.IOException;
import java.time.Duration;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.error.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

@RequiredArgsConstructor
public class JsonLoginFailureHandler implements AuthenticationFailureHandler {

	private final JsonMapper jsonMapper;

	@Override
	public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
			AuthenticationException exception) throws IOException {
		if (exception instanceof LoginLimitExceededException limitExceeded) {
			response.setHeader(HttpHeaders.RETRY_AFTER, String.valueOf(toSecondsRoundedUp(limitExceeded.getRetryAfter())));
		}
		ErrorCode errorCode = toErrorCode(exception);
		SecurityResponseWriter.write(response, jsonMapper, errorCode.getStatus(),
				new ErrorResponse(errorCode.name(), errorCode.getMessage()));
	}

	// 로그인 실패의 원인은 구분하지 않는다. 시도 제한과 DB 장애 등 시스템 오류만 나눈다.
	private static ErrorCode toErrorCode(AuthenticationException exception) {
		if (exception instanceof LoginLimitExceededException) {
			return ErrorCode.TOO_MANY_LOGIN_ATTEMPTS;
		}
		if (exception instanceof AuthenticationServiceException) {
			return ErrorCode.INTERNAL_ERROR;
		}
		return ErrorCode.LOGIN_FAILED;
	}

	private static long toSecondsRoundedUp(Duration duration) {
		return duration.plusNanos(999_999_999).toSeconds();
	}

}
