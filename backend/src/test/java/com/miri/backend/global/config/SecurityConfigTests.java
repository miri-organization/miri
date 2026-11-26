package com.miri.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.UserRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.global.security.CsrfController;

// 슬라이스 테스트에는 BackendApplication의 exclude가 적용되지 않으므로 같은 구성을 다시 지정한다.
@WebMvcTest(controllers = CsrfController.class,
		excludeAutoConfiguration = UserDetailsServiceAutoConfiguration.class)
@Import({ SecurityConfig.class, SecurityConfigTests.TestController.class })
class SecurityConfigTests {

	private static final String PROTECTED_PATH = "/api/test/protected";

	private static final String UNDEFINED_PATH = "/test/undefined";

	@Autowired
	private MockMvc mockMvc;

	// 공개 경로와 CSRF 토큰 발급

	@Test
	void issuesCsrfTokenToAnonymousUser() throws Exception {
		mockMvc.perform(get("/api/auth/csrf"))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.headerName").value("X-CSRF-TOKEN"))
				.andExpect(jsonPath("$.token").isNotEmpty())
				.andExpect(jsonPath("$.length()").value(2))
				.andExpect(header().string("Cache-Control", containsString("no-store")));
	}

	// 인증과 인가

	@Test
	void rejectsAnonymousRequestToProtectedPath() throws Exception {
		mockMvc.perform(get(PROTECTED_PATH)).andExpectAll(unauthenticated());
	}

	@Test
	void doesNotCreateSessionForRejectedAnonymousRequest() throws Exception {
		MvcResult result = mockMvc.perform(get(PROTECTED_PATH)).andExpect(status().isUnauthorized()).andReturn();

		assertThat(result.getRequest().getSession(false)).isNull();
	}

	@Test
	void allowsUserRoleToProtectedPath() throws Exception {
		mockMvc.perform(get(PROTECTED_PATH).with(member())).andExpect(status().isOk());
	}

	@Test
	void rejectsAuthenticatedUserWithoutUserRole() throws Exception {
		mockMvc.perform(get(PROTECTED_PATH).with(user("pending").roles("PENDING"))).andExpectAll(accessDenied());
	}

	@Test
	void rejectsPathOutsideDefinedRules() throws Exception {
		mockMvc.perform(get(UNDEFINED_PATH)).andExpectAll(unauthenticated());
		mockMvc.perform(get(UNDEFINED_PATH).with(member())).andExpectAll(accessDenied());
	}

	@Test
	void opensOnlyGetMethodOfCsrfPath() throws Exception {
		mockMvc.perform(post("/api/auth/csrf").with(csrf())).andExpectAll(unauthenticated());
	}

	// 사용하지 않는 기본 기능

	@ParameterizedTest
	@ValueSource(strings = { "/login", "/logout", "/" })
	void doesNotExposeDefaultPagesOrRedirect(String path) throws Exception {
		mockMvc.perform(get(path).accept(MediaType.TEXT_HTML))
				.andExpect(header().doesNotExist("Location"))
				.andExpectAll(unauthenticated());
	}

	@ParameterizedTest
	@ValueSource(strings = { "/login", "/logout" })
	void doesNotProcessDefaultLoginAndLogoutRequests(String path) throws Exception {
		mockMvc.perform(post(path).with(csrf()))
				.andExpect(header().doesNotExist("Location"))
				.andExpectAll(unauthenticated());
	}

	@Test
	void doesNotUseHttpBasic() throws Exception {
		mockMvc.perform(get(PROTECTED_PATH).with(httpBasic("user", "password")))
				.andExpect(header().doesNotExist("WWW-Authenticate"))
				.andExpectAll(unauthenticated());
	}

	// CSRF 검증

	@Test
	void rejectsRequestWithoutCsrfToken() throws Exception {
		mockMvc.perform(post(PROTECTED_PATH).with(member())).andExpectAll(invalidCsrfToken());
	}

	@Test
	void rejectsRequestWithInvalidCsrfToken() throws Exception {
		CsrfResponse csrf = fetchCsrf();

		mockMvc.perform(post(PROTECTED_PATH).with(member()).session(csrf.session()).header(csrf.headerName(), "invalid"))
				.andExpectAll(invalidCsrfToken());
	}

	@Test
	void rejectsCsrfTokenIssuedToAnotherSession() throws Exception {
		CsrfResponse mine = fetchCsrf();
		CsrfResponse other = fetchCsrf();

		mockMvc.perform(post(PROTECTED_PATH).with(member()).session(mine.session()).header(other.headerName(), other.token()))
				.andExpectAll(invalidCsrfToken());
	}

	@Test
	void acceptsIssuedCsrfToken() throws Exception {
		CsrfResponse csrf = fetchCsrf();

		mockMvc.perform(post(PROTECTED_PATH).with(member()).session(csrf.session()).header(csrf.headerName(), csrf.token()))
				.andExpect(status().isOk());
	}

	// 실제 API가 없어도 CSRF 검증이 먼저 적용되는지 확인한다.
	@ParameterizedTest
	@ValueSource(strings = { "/api/auth/signup", "/api/auth/login", "/api/auth/logout" })
	void protectsAnonymousChangeRequestsUnderAuthPath(String path) throws Exception {
		mockMvc.perform(post(path)).andExpectAll(invalidCsrfToken());
	}

	private CsrfResponse fetchCsrf() throws Exception {
		MvcResult result = mockMvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
		String body = result.getResponse().getContentAsString();
		return new CsrfResponse((MockHttpSession) result.getRequest().getSession(false),
				JsonPath.read(body, "$.headerName"), JsonPath.read(body, "$.token"));
	}

	private static UserRequestPostProcessor member() {
		return user("member").roles("USER");
	}

	private static ResultMatcher[] unauthenticated() {
		return jsonError(401, "UNAUTHENTICATED", "로그인 후 이용할 수 있습니다.");
	}

	private static ResultMatcher[] accessDenied() {
		return jsonError(403, "ACCESS_DENIED", "접근 권한이 없습니다.");
	}

	private static ResultMatcher[] invalidCsrfToken() {
		return jsonError(403, "INVALID_CSRF_TOKEN", "요청을 확인할 수 없습니다. 다시 시도해 주세요.");
	}

	private static ResultMatcher[] jsonError(int status, String code, String message) {
		return new ResultMatcher[] {
				status().is(status),
				content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON),
				jsonPath("$.code").value(code),
				jsonPath("$.message").value(message),
				jsonPath("$.length()").value(2) };
	}

	private record CsrfResponse(MockHttpSession session, String headerName, String token) {
	}

	@RestController
	static class TestController {

		@GetMapping({ PROTECTED_PATH, UNDEFINED_PATH })
		String read() {
			return "ok";
		}

		@PostMapping(PROTECTED_PATH)
		String write() {
			return "ok";
		}

	}

}
