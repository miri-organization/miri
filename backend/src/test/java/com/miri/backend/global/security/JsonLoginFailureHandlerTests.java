package com.miri.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;

import tools.jackson.databind.json.JsonMapper;

class JsonLoginFailureHandlerTests {

	private final JsonLoginFailureHandler handler = new JsonLoginFailureHandler(new JsonMapper());

	@Test
	void respondsUnauthorizedToInvalidCredentials() throws Exception {
		MockHttpServletResponse response = handle(new BadCredentialsException("Bad credentials"));

		assertThat(response.getStatus()).isEqualTo(401);
		assertThat(response.getContentAsString())
				.isEqualTo("{\"code\":\"LOGIN_FAILED\",\"message\":\"이메일 또는 비밀번호를 확인해 주세요.\"}");
	}

	@Test
	void respondsServerErrorToSystemFailureWithoutDetails() throws Exception {
		MockHttpServletResponse response = handle(
				new InternalAuthenticationServiceException("could not open JDBC connection"));

		assertThat(response.getStatus()).isEqualTo(500);
		assertThat(response.getContentAsString())
				.isEqualTo("{\"code\":\"INTERNAL_ERROR\",\"message\":\"요청을 처리하지 못했습니다.\"}");
	}

	@Test
	void respondsTooManyRequestsWithRetryAfterRoundedUp() throws Exception {
		MockHttpServletResponse response = handle(new LoginLimitExceededException(Duration.ofMillis(60_001)));

		assertThat(response.getStatus()).isEqualTo(429);
		assertThat(response.getHeader("Retry-After")).isEqualTo("61");
		assertThat(response.getContentAsString()).isEqualTo(
				"{\"code\":\"TOO_MANY_LOGIN_ATTEMPTS\",\"message\":\"로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요.\"}");
	}

	private MockHttpServletResponse handle(AuthenticationException exception) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		handler.onAuthenticationFailure(new MockHttpServletRequest(), response, exception);
		return response;
	}

}
