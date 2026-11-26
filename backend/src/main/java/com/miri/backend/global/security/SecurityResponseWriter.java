package com.miri.backend.global.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

final class SecurityResponseWriter {

	private SecurityResponseWriter() {
	}

	// 보안 필터는 Controller보다 먼저 실행되어 @RestControllerAdvice를 사용할 수 없으므로 직접 작성한다.
	static void write(HttpServletResponse response, JsonMapper jsonMapper, HttpStatus status, Object body)
			throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		response.setCharacterEncoding(StandardCharsets.UTF_8);
		response.getWriter().write(jsonMapper.writeValueAsString(body));
	}

}
