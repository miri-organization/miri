package com.miri.backend.global.security;

import java.util.Enumeration;
import java.util.regex.Pattern;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** 세션 인증과 CSRF를 통과한 요청에서 화면이 예상한 회원을 확인한다. */
@Configuration(proxyBeanMethods = false)
public class ActorBinding implements WebMvcConfigurer {

	public static final String EXPECTED_ACTOR = "X-Miri-Expected-Actor";

	public static final String ACTUAL_ACTOR = "X-Miri-Actor";

	public static final String GUEST = "guest";

	private static final String RECRUITMENTS = "/api/recruitments";

	private static final Pattern MEMBER_ID = Pattern.compile("[1-9][0-9]{0,18}");

	private static final String MAX_MEMBER_ID = Long.toString(Long.MAX_VALUE);

	/** MVC 매핑과 OpenAPI에서 같은 경로 정책을 사용한다. */
	public static boolean applies(String method, String path) {
		return path.startsWith(RECRUITMENTS + "/") || (path.equals(RECRUITMENTS) && method.equals("POST"))
				|| ((path.equals("/api/members/me/recruitments") || path.equals("/api/members/me/contribution-points")
						|| path.equals("/api/members/me/pickup-stats"))
						&& (method.equals("GET") || method.equals("HEAD")))
				|| (path.equals("/api/members/me/nickname") && method.equals("PATCH"));
	}

	@Override
	public void addInterceptors(InterceptorRegistry registry) {
		registry.addInterceptor(new HandlerInterceptor() {
			@Override
			public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
				if (request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE) instanceof String path
						&& applies(request.getMethod(), path)) {
					bindActor(request, response);
				}
				return true;
			}
		}).addPathPatterns("/api/**");
	}

	private static void bindActor(HttpServletRequest request, HttpServletResponse response) {
		response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		String expected = expectedActor(request.getHeaders(EXPECTED_ACTOR));
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		String actual = authentication != null && authentication.isAuthenticated()
				&& authentication.getPrincipal() instanceof MemberPrincipal principal
				? Long.toString(principal.memberId()) : GUEST;
		if (!actual.equals(expected)) {
			throw new BusinessException(ErrorCode.ACCOUNT_CHANGED);
		}
		response.setHeader(ACTUAL_ACTOR, actual);
	}

	private static String expectedActor(Enumeration<String> headers) {
		if (!headers.hasMoreElements()) {
			throw new BusinessException(ErrorCode.INVALID_EXPECTED_ACTOR);
		}
		String value = headers.nextElement();
		if (headers.hasMoreElements() || (!GUEST.equals(value) && !validMemberId(value))) {
			throw new BusinessException(ErrorCode.INVALID_EXPECTED_ACTOR);
		}
		return value;
	}

	private static boolean validMemberId(String value) {
		return MEMBER_ID.matcher(value).matches()
				&& (value.length() < MAX_MEMBER_ID.length() || value.compareTo(MAX_MEMBER_ID) <= 0);
	}

}
