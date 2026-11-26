package com.miri.backend.global.security;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

import com.miri.backend.global.error.ErrorResponse;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

@RequiredArgsConstructor
public class JsonAccessDeniedHandler implements AccessDeniedHandler {

	private final JsonMapper jsonMapper;

	@Override
	public void handle(HttpServletRequest request, HttpServletResponse response,
			AccessDeniedException accessDeniedException) throws IOException {
		SecurityResponseWriter.write(response, jsonMapper, HttpStatus.FORBIDDEN, toErrorResponse(accessDeniedException));
	}

	// 프론트엔드가 토큰을 다시 발급받아야 하는 경우를 권한 부족과 구분할 수 있게 한다.
	private static ErrorResponse toErrorResponse(AccessDeniedException exception) {
		if (exception instanceof CsrfException) {
			return new ErrorResponse("INVALID_CSRF_TOKEN", "요청을 확인할 수 없습니다. 다시 시도해 주세요.");
		}
		return new ErrorResponse("ACCESS_DENIED", "접근 권한이 없습니다.");
	}

}
