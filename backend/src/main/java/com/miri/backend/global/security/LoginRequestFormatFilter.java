package com.miri.backend.global.security;

import java.io.IOException;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpMethod;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.error.ErrorResponse;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * 로그인 자격 증명을 폼 본문으로만 받는다.
 * Form Login은 getParameter()로 쿼리와 본문을 구분하지 않고 읽으므로, URL에 비밀번호가 담겨 로그나 기록에 남을 수 있다.
 * 인증하기 전에 거부하므로 로그인 실패 횟수에 집계하지 않는다.
 */
public class LoginRequestFormatFilter extends OncePerRequestFilter {

	private final RequestMatcher loginRequest;

	private final JsonMapper jsonMapper;

	public LoginRequestFormatFilter(String loginProcessingUrl, JsonMapper jsonMapper) {
		this.loginRequest = PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, loginProcessingUrl);
		this.jsonMapper = jsonMapper;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !loginRequest.matches(request);
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
			throws ServletException, IOException {
		if (request.getQueryString() != null) {
			reject(response, ErrorCode.INVALID_INPUT);
			return;
		}
		if (!isFormUrlencoded(request.getContentType())) {
			reject(response, ErrorCode.UNSUPPORTED_MEDIA_TYPE);
			return;
		}
		filterChain.doFilter(request, response);
	}

	private static boolean isFormUrlencoded(@Nullable String contentType) {
		if (contentType == null) {
			return false;
		}
		try {
			return MediaType.APPLICATION_FORM_URLENCODED.equalsTypeAndSubtype(MediaType.parseMediaType(contentType));
		}
		catch (InvalidMediaTypeException exception) {
			return false;
		}
	}

	// 요청 URL과 입력값은 응답과 로그에 남기지 않는다.
	private void reject(HttpServletResponse response, ErrorCode errorCode) throws IOException {
		SecurityResponseWriter.write(response, jsonMapper, errorCode.getStatus(),
				new ErrorResponse(errorCode.name(), errorCode.getMessage()));
	}

}
