package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.authenticated;
import static org.springframework.security.test.web.servlet.response.SecurityMockMvcResultMatchers.unauthenticated;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.ObjectOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.member.service.SignupService;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LoginApiTests {

	private static final String LOGIN = "/api/auth/login";

	private static final String LOGOUT = "/api/auth/logout";

	/** 실제 API가 없는 보호 경로. 미인증이면 401, 인증과 인가를 통과하면 404다. */
	private static final String PROTECTED = "/api/test/protected";

	private static final String EMAIL = "kim@example.com";

	private static final String PASSWORD = "correct-password";

	private static final String FAILURE = "{\"code\":\"LOGIN_FAILED\",\"message\":\"이메일 또는 비밀번호를 확인해 주세요.\"}";

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private SignupService signupService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	private static final AtomicInteger CLIENT_NUMBER = new AtomicInteger();

	private String clientIp;

	private MockMvc mockMvc;

	private Member member;

	@BeforeEach
	void setUp() {
		// 로그인 실패 횟수가 다른 테스트와 섞이지 않도록 테스트마다 다른 IP를 사용한다.
		clientIp = "10.0.0." + CLIENT_NUMBER.incrementAndGet();
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext)
				.apply(springSecurity())
				.defaultRequest(get("/").remoteAddress(clientIp))
				.build();
		member = signupService.signup(EMAIL, PASSWORD, "kim");
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	// 로그인

	@ParameterizedTest
	@ValueSource(strings = { EMAIL, "  Kim@Example.COM  " })
	void logsInWithNormalizedEmail(String email) throws Exception {
		mockMvc.perform(login(email, PASSWORD).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(content().json("{\"memberId\":" + member.getId() + "}"))
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(header().doesNotExist("Location"))
				.andExpect(authenticatedAs(member));
	}

	@Test
	void comparesPasswordWithoutTrimming() throws Exception {
		signupService.signup("lee@example.com", "  pass  word  ", "lee");

		mockMvc.perform(login("lee@example.com", "pass  word").with(csrf())).andExpectAll(loginFailed());
		mockMvc.perform(login("lee@example.com", "  pass  word  ").with(csrf())).andExpect(status().isOk());
	}

	@ParameterizedTest
	@CsvSource({
			"lee@example.com, correct-password",
			"kim@example.com, wrong-password",
			"kim@example.com, ''",
			"invalid, correct-password",
			"'', ''" })
	void respondsSameFailureToInvalidLogin(String email, String password) throws Exception {
		mockMvc.perform(login(email, password).with(csrf())).andExpectAll(loginFailed());
	}

	@Test
	void respondsSameFailureWhenParametersAreMissing() throws Exception {
		mockMvc.perform(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_FORM_URLENCODED))
				.andExpectAll(loginFailed());
		mockMvc.perform(post(LOGIN).with(csrf()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.param("email", "kim@example.com"))
				.andExpectAll(loginFailed());
	}

	@Test
	void respondsSameFailureToMemberWithoutLocalCredential() throws Exception {
		memberRepository.save(Member.create("social@example.com", "social"));

		mockMvc.perform(login("social@example.com", PASSWORD).with(csrf())).andExpectAll(loginFailed());
	}

	@Test
	void doesNotAcceptPasswordOver72BytesSharingFirst72Bytes() throws Exception {
		String longest = "가".repeat(24);
		signupService.signup("lee@example.com", longest, "lee");

		// BCrypt는 72바이트까지만 비교하므로 검사하지 않으면 로그인된다.
		mockMvc.perform(login("lee@example.com", longest + "a").with(csrf())).andExpectAll(loginFailed());
		mockMvc.perform(login("lee@example.com", longest).with(csrf())).andExpect(status().isOk());
	}

	@Test
	void doesNotLogInWithGetRequest() throws Exception {
		mockMvc.perform(get(LOGIN).queryParam("email", EMAIL).queryParam("password", PASSWORD))
				.andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	// 세션

	@Test
	void keepsAuthenticationInSession() throws Exception {
		MockHttpSession session = loggedInSession();

		mockMvc.perform(get(PROTECTED).session(session)).andExpect(status().isNotFound())
				.andExpect(authenticatedAs(member));
	}

	@Test
	void storesOnlyMemberIdAndAuthoritiesInSession() throws Exception {
		String hash = localCredentialRepository.findByMemberEmail(EMAIL).orElseThrow().getPasswordHash();
		MockHttpSession session = loggedInSession();

		SecurityContext context = (SecurityContext) session
				.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
		assertThat(context.getAuthentication().getPrincipal()).isEqualTo(new MemberPrincipal(member.getId()));
		assertThat(context.getAuthentication().getCredentials()).isNull();
		assertThat(context.getAuthentication().getDetails()).isNull();
		// 참조하는 객체까지 모두 직렬화하여 남아 있는 값이 없는지 확인한다.
		assertThat(serialize(session)).contains("MemberPrincipal")
				.doesNotContain(PASSWORD, hash, hash.substring("{bcrypt}".length()), EMAIL, "kim", clientIp);
	}

	@Test
	void doesNotAuthenticateSessionAfterFailure() throws Exception {
		Csrf csrf = fetchCsrf(null);

		mockMvc.perform(login(EMAIL, "wrong-password").session(csrf.session()).header(csrf.headerName(), csrf.token()))
				.andExpectAll(loginFailed());

		mockMvc.perform(get(PROTECTED).session(csrf.session())).andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	@Test
	void replacesPrincipalWhenLoggingInAsAnotherMember() throws Exception {
		Member lee = signupService.signup("lee@example.com", PASSWORD, "lee");
		MockHttpSession session = loggedInSession();
		Csrf csrf = fetchCsrf(session);

		mockMvc.perform(login("lee@example.com", PASSWORD).session(session).header(csrf.headerName(), csrf.token()))
				.andExpect(status().isOk());

		mockMvc.perform(get(PROTECTED).session(session)).andExpect(authenticatedAs(lee));
	}

	@Test
	void rejectsSignupOfLoggedInMember() throws Exception {
		MockHttpSession session = loggedInSession();
		Csrf csrf = fetchCsrf(session);

		mockMvc.perform(post("/api/auth/signup").session(session).header(csrf.headerName(), csrf.token())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"email\":\"lee@example.com\",\"password\":\"correct-password\",\"nickname\":\"lee\"}"))
				.andExpectAll(error(403, "ACCESS_DENIED"));
	}

	// 로그아웃

	@Test
	void invalidatesSessionOnLogout() throws Exception {
		MockHttpSession session = loggedInSession();
		Csrf csrf = fetchCsrf(session);

		mockMvc.perform(post(LOGOUT).session(session).header(csrf.headerName(), csrf.token()))
				.andExpect(status().isNoContent())
				.andExpect(content().string(""))
				.andExpect(header().doesNotExist("Location"))
				.andExpect(unauthenticated());

		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void doesNotLogOutWithGetRequest() throws Exception {
		MockHttpSession session = loggedInSession();

		mockMvc.perform(get(LOGOUT).session(session)).andExpect(status().isNotFound());

		mockMvc.perform(get(PROTECTED).session(session)).andExpect(authenticatedAs(member));
	}

	// CSRF

	@Test
	void requiresCsrfTokenForLogin() throws Exception {
		mockMvc.perform(login(EMAIL, PASSWORD)).andExpectAll(error(403, "INVALID_CSRF_TOKEN"))
				.andExpect(unauthenticated());
	}

	@Test
	void requiresCsrfTokenForLogout() throws Exception {
		MockHttpSession session = loggedInSession();

		mockMvc.perform(post(LOGOUT).session(session)).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		mockMvc.perform(get(PROTECTED).session(session)).andExpect(authenticatedAs(member));
	}

	@Test
	void invalidatesCsrfTokenOnLoginAndIssuesNewOne() throws Exception {
		Csrf before = fetchCsrf(null);
		MockHttpSession session = before.session();
		mockMvc.perform(login(EMAIL, PASSWORD).session(session).header(before.headerName(), before.token()))
				.andExpect(status().isOk());

		mockMvc.perform(post(LOGOUT).session(session).header(before.headerName(), before.token()))
				.andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		Csrf after = fetchCsrf(session);
		mockMvc.perform(post(LOGOUT).session(session).header(after.headerName(), after.token()))
				.andExpect(status().isNoContent());
	}

	private MockHttpSession loggedInSession() throws Exception {
		Csrf csrf = fetchCsrf(null);
		mockMvc.perform(login(EMAIL, PASSWORD).session(csrf.session()).header(csrf.headerName(), csrf.token()))
				.andExpect(status().isOk());
		return csrf.session();
	}

	private Csrf fetchCsrf(MockHttpSession session) throws Exception {
		MockHttpServletRequestBuilder request = get("/api/auth/csrf");
		if (session != null) {
			request.session(session);
		}
		MvcResult result = mockMvc.perform(request).andExpect(status().isOk()).andReturn();
		String body = result.getResponse().getContentAsString();
		return new Csrf((MockHttpSession) result.getRequest().getSession(false), JsonPath.read(body, "$.headerName"),
				JsonPath.read(body, "$.token"));
	}

	private static MockHttpServletRequestBuilder login(String email, String password) {
		return post(LOGIN).contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.param("email", email)
				.param("password", password);
	}

	private static ResultMatcher authenticatedAs(Member member) {
		return authenticated().withAuthentication(authentication -> {
			assertThat(authentication.getPrincipal()).isEqualTo(new MemberPrincipal(member.getId()));
			assertThat(authentication.getName()).isEqualTo(member.getId().toString());
			assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority)
					.contains("ROLE_USER");
		});
	}

	private static ResultMatcher[] loginFailed() {
		return new ResultMatcher[] {
				status().isUnauthorized(),
				content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON),
				content().string(FAILURE),
				header().doesNotExist("Location"),
				header().doesNotExist("WWW-Authenticate"),
				unauthenticated() };
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] { status().is(status), jsonPath("$.code").value(code) };
	}

	private static String serialize(MockHttpSession session) throws Exception {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
			for (String name : Collections.list(session.getAttributeNames())) {
				output.writeObject(session.getAttribute(name));
			}
		}
		return bytes.toString(StandardCharsets.ISO_8859_1);
	}

	private record Csrf(MockHttpSession session, String headerName, String token) {
	}

}
