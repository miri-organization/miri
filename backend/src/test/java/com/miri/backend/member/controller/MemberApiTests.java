package com.miri.backend.member.controller;

import static com.miri.backend.ExpectedActorRequests.EXPECTED_ACTOR_HEADER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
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
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.member.service.SignupService;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MemberApiTests {

	private static final String ME = "/api/members/me";

	private static final String NICKNAME = "/api/members/me/nickname";

	private static final String PASSWORD = "correct-password";

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private SignupService signupService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	private MockMvc mockMvc;

	private Member kim;

	private Member lee;

	private MockHttpSession session;

	@BeforeEach
	void setUp() throws Exception {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		kim = signupService.signup("kim@example.com", PASSWORD, "kim");
		lee = signupService.signup("lee@example.com", PASSWORD, "lee");
		session = new MockHttpSession();
		mockMvc.perform(post("/api/auth/login").with(csrf()).session(session)
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.param("email", "kim@example.com").param("password", PASSWORD)).andExpect(status().isOk());
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void returnsCurrentMember() throws Exception {
		mockMvc.perform(get(ME).session(session))
				.andExpectAll(me("kim"))
				.andExpect(content().string(not(containsString(PASSWORD))))
				.andExpect(content().string(not(containsString("bcrypt"))));
	}

	@Test
	void rejectsUnauthenticatedRequests() throws Exception {
		mockMvc.perform(get(ME)).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(changeNickname("{\"nickname\":\"NewKim\"}").with(csrf()))
				.andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	@Test
	void changesNicknameAndKeepsSession() throws Exception {
		mockMvc.perform(changeNickname("{\"nickname\":\"NewKim\"}").session(session).with(csrf()))
				.andExpectAll(me("NewKim"));

		mockMvc.perform(get(ME).session(session)).andExpectAll(me("NewKim"));
	}

	@Test
	void ignoresMemberIdInRequestBody() throws Exception {
		mockMvc.perform(changeNickname("{\"memberId\":" + lee.getId() + ",\"nickname\":\"NewKim\"}").session(session)
				.with(csrf())).andExpectAll(me("NewKim"));

		assertThat(memberRepository.findById(lee.getId()).orElseThrow().getNickname()).isEqualTo("lee");
	}

	@ParameterizedTest
	@ValueSource(strings = { "kim", "KIM" })
	void allowsOwnNickname(String nickname) throws Exception {
		mockMvc.perform(changeNickname("{\"nickname\":\"" + nickname + "\"}").session(session).with(csrf()))
				.andExpectAll(me(nickname));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"nickname\":\"k!\"} | 400 | INVALID_NICKNAME",
			"{\"nickname\":\"\"} | 400 | INVALID_NICKNAME",
			"{\"nickname\":null} | 400 | INVALID_INPUT",
			"{} | 400 | INVALID_INPUT",
			"{ | 400 | INVALID_INPUT",
			"{\"nickname\":\"LEE\"} | 409 | DUPLICATE_NICKNAME" })
	void rejectsInvalidOrDuplicateNickname(String body, int status, String code) throws Exception {
		mockMvc.perform(changeNickname(body).session(session).with(csrf())).andExpectAll(error(status, code));

		mockMvc.perform(get(ME).session(session)).andExpectAll(me("kim"));
	}

	@Test
	void requiresCsrfToken() throws Exception {
		mockMvc.perform(changeNickname("{\"nickname\":\"NewKim\"}").session(session))
				.andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		mockMvc.perform(get(ME).session(session)).andExpectAll(me("kim"));
	}

	private MockHttpServletRequestBuilder changeNickname(String body) {
		return patch(NICKNAME).header(EXPECTED_ACTOR_HEADER, kim.getId())
				.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private ResultMatcher[] me(String nickname) {
		return new ResultMatcher[] {
				status().isOk(),
				jsonPath("$.memberId").value(kim.getId()),
				jsonPath("$.email").value("kim@example.com"),
				jsonPath("$.emailVerified").value(false),
				jsonPath("$.nickname").value(nickname),
				jsonPath("$.length()").value(4) };
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
