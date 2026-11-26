package com.miri.backend.member.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.dto.SignupRequest;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SignupApiTests {

	private static final String PATH = "/api/auth/signup";

	private static final String VALID_BODY = body("Kim@Example.com", "correct-password", "Kim");

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		// 다른 통합 테스트와 같은 컨텍스트를 재사용하기 위해 @AutoConfigureMockMvc 대신 직접 만든다.
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void createsMember() throws Exception {
		MvcResult result = mockMvc.perform(signup(VALID_BODY).with(csrf()))
				.andExpect(status().isCreated())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.email").value("kim@example.com"))
				.andExpect(jsonPath("$.nickname").value("Kim"))
				.andExpect(jsonPath("$.length()").value(3))
				.andExpect(content().string(not(containsString("correct-password"))))
				.andExpect(content().string(not(containsString("bcrypt"))))
				.andReturn();

		Number memberId = JsonPath.read(result.getResponse().getContentAsString(), "$.memberId");
		Member member = memberRepository.findByEmail("kim@example.com").orElseThrow();
		assertThat(memberId.longValue()).isEqualTo(member.getId());
		assertThat(localCredentialRepository.existsById(member.getId())).isTrue();
	}

	@Test
	void doesNotLogInAfterSignup() throws Exception {
		MvcResult csrfResult = mockMvc.perform(get("/api/auth/csrf")).andReturn();
		MockHttpSession session = (MockHttpSession) csrfResult.getRequest().getSession(false);
		String body = csrfResult.getResponse().getContentAsString();

		mockMvc.perform(signup(VALID_BODY).session(session)
				.header(JsonPath.read(body, "$.headerName"), JsonPath.<String>read(body, "$.token")))
				.andExpect(status().isCreated())
				.andExpect(header().doesNotExist("Location"));

		assertThat(session.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY)).isNull();
		mockMvc.perform(get("/api/members/me").session(session)).andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	@Test
	void rejectsRequestWithoutCsrfToken() throws Exception {
		mockMvc.perform(signup(VALID_BODY)).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		assertThat(memberRepository.count()).isZero();
	}

	@Test
	void rejectsAuthenticatedMember() throws Exception {
		mockMvc.perform(signup(VALID_BODY).with(csrf()).with(user("member").roles("USER")))
				.andExpectAll(error(403, "ACCESS_DENIED"));

		assertThat(memberRepository.count()).isZero();
	}

	@ParameterizedTest
	@CsvSource({
			"kim, correct-password, Kim, INVALID_EMAIL",
			"kim@example.com, short, Kim, INVALID_PASSWORD",
			"kim@example.com, correct-password, k!, INVALID_NICKNAME",
			"'', correct-password, Kim, INVALID_EMAIL",
			"kim@example.com, '', Kim, INVALID_PASSWORD",
			"kim@example.com, correct-password, '', INVALID_NICKNAME" })
	void rejectsValueAgainstMemberPolicy(String email, String password, String nickname, String code) throws Exception {
		mockMvc.perform(signup(body(email, password, nickname)).with(csrf())).andExpectAll(error(400, code));

		assertThat(memberRepository.count()).isZero();
	}

	// 검증에서 재현된 사례: strip()이 U+001C를 지워 가입되었다.
	@Test
	void rejectsEmailWithControlCharacterRemovedByStrip() throws Exception {
		mockMvc.perform(signup("{\"email\":\"\\u001Ckim@example.com\",\"password\":\"correct-password\",\"nickname\":\"Kim\"}")
				.with(csrf())).andExpectAll(error(400, "INVALID_EMAIL"));

		assertThat(memberRepository.count()).isZero();
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{\"password\":\"correct-password\",\"nickname\":\"Kim\"}",
			"{\"email\":\"kim@example.com\",\"nickname\":\"Kim\"}",
			"{\"email\":\"kim@example.com\",\"password\":\"correct-password\"}",
			"{\"email\":null,\"password\":null,\"nickname\":null}",
			"{\"email\":{},\"password\":\"correct-password\",\"nickname\":\"Kim\"}",
			"{\"email\":", "" })
	void rejectsMissingOrMalformedInput(String body) throws Exception {
		mockMvc.perform(signup(body).with(csrf())).andExpectAll(error(400, "INVALID_INPUT"));
	}

	@Test
	void rejectsNonJsonRequest() throws Exception {
		mockMvc.perform(post(PATH).with(csrf()).contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.param("email", "kim@example.com"))
				.andExpectAll(error(415, "UNSUPPORTED_MEDIA_TYPE"));
	}

	@Test
	void rejectsDuplicateEmail() throws Exception {
		mockMvc.perform(signup(VALID_BODY).with(csrf())).andExpect(status().isCreated());

		mockMvc.perform(signup(body("KIM@example.com", "correct-password", "Lee")).with(csrf()))
				.andExpectAll(error(409, "DUPLICATE_EMAIL"));
	}

	@Test
	void rejectsDuplicateNickname() throws Exception {
		mockMvc.perform(signup(VALID_BODY).with(csrf())).andExpect(status().isCreated());

		mockMvc.perform(signup(body("lee@example.com", "correct-password", "kIM")).with(csrf()))
				.andExpectAll(error(409, "DUPLICATE_NICKNAME"));
	}

	@Test
	void doesNotExposePasswordInRequestToString() {
		assertThat(new SignupRequest("kim@example.com", "correct-password", "Kim").toString())
				.doesNotContain("correct-password");
	}

	private static MockHttpServletRequestBuilder signup(String body) {
		return post(PATH).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private static String body(String email, String password, String nickname) {
		return "{\"email\":\"%s\",\"password\":\"%s\",\"nickname\":\"%s\"}".formatted(email, password, nickname);
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON),
				jsonPath("$.code").value(code),
				jsonPath("$.message").isNotEmpty(),
				jsonPath("$.length()").value(2) };
	}

}
