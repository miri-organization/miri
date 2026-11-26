package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.member.service.SignupService;

// 제한 기록은 공유 컨텍스트에 남으므로 테스트마다 다른 이메일과 IP를 사용한다.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class LoginLimitApiTests {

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

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void respondsTooManyRequestsAfterFiveFailures() throws Exception {
		signupService.signup("limit1@example.com", PASSWORD, "limit1");
		// 대소문자와 공백이 달라도 같은 이메일로 집계한다.
		for (String email : List.of("limit1@example.com", "LIMIT1@example.com", " limit1@example.com ",
				"Limit1@Example.com", "limit1@EXAMPLE.com")) {
			mockMvc.perform(login(email, "wrong-password", "10.1.0.1").with(csrf())).andExpectAll(loginFailed());
		}

		// 올바른 비밀번호도 인증하지 않는다.
		mockMvc.perform(login("limit1@example.com", PASSWORD, "10.1.0.1").with(csrf())).andExpectAll(limited());
		mockMvc.perform(login("limit1@example.com", PASSWORD, "10.1.0.2").with(csrf())).andExpect(status().isOk());
	}

	@Test
	void limitsEmailThatDoesNotExist() throws Exception {
		for (int i = 0; i < 5; i++) {
			mockMvc.perform(login("unknown@example.com", PASSWORD, "10.1.1.1").with(csrf())).andExpectAll(loginFailed());
		}

		mockMvc.perform(login("unknown@example.com", PASSWORD, "10.1.1.1").with(csrf())).andExpectAll(limited());
	}

	@Test
	void resetsFailuresOfEmailOnSuccess() throws Exception {
		signupService.signup("limit2@example.com", PASSWORD, "limit2");
		for (int round = 0; round < 2; round++) {
			for (int i = 0; i < 4; i++) {
				mockMvc.perform(login("limit2@example.com", "wrong-password", "10.1.2.1").with(csrf()))
						.andExpectAll(loginFailed());
			}
			mockMvc.perform(login("limit2@example.com", PASSWORD, "10.1.2.1").with(csrf())).andExpect(status().isOk());
		}
	}

	@Test
	void doesNotCountRequestRejectedByCsrf() throws Exception {
		signupService.signup("limit3@example.com", PASSWORD, "limit3");
		for (int i = 0; i < 10; i++) {
			mockMvc.perform(login("limit3@example.com", "wrong-password", "10.1.3.1")).andExpect(status().isForbidden());
		}

		mockMvc.perform(login("limit3@example.com", PASSWORD, "10.1.3.1").with(csrf())).andExpect(status().isOk());
	}

	@Test
	void doesNotTrustForwardedHeader() throws Exception {
		for (int i = 0; i < 5; i++) {
			mockMvc.perform(login("limit4@example.com", PASSWORD, "10.1.4.1").with(csrf())
					.header("X-Forwarded-For", "203.0.113." + i)).andExpectAll(loginFailed());
		}

		mockMvc.perform(login("limit4@example.com", PASSWORD, "10.1.4.1").with(csrf())
				.header("X-Forwarded-For", "203.0.113.99")).andExpectAll(limited());
	}

	@Test
	void doesNotExceedLimitOnConcurrentRequests() throws Exception {
		signupService.signup("limit5@example.com", PASSWORD, "limit5");
		int threads = 20;
		CyclicBarrier barrier = new CyclicBarrier(threads);
		Callable<Integer> task = () -> {
			barrier.await(10, TimeUnit.SECONDS);
			return mockMvc.perform(login("limit5@example.com", "wrong-password", "10.1.5.1").with(csrf()))
					.andReturn().getResponse().getStatus();
		};

		List<Integer> statuses = new ArrayList<>();
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			for (Future<Integer> future : executor.invokeAll(Collections.nCopies(threads, task))) {
				statuses.add(future.get());
			}
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(statuses).containsOnly(401, 429).filteredOn(status -> status == 401).hasSize(5);
	}

	private static MockHttpServletRequestBuilder login(String email, String password, String clientIp) {
		return post("/api/auth/login").contentType(MediaType.APPLICATION_FORM_URLENCODED).param("email", email).param("password", password).remoteAddress(clientIp);
	}

	private static ResultMatcher[] loginFailed() {
		return new ResultMatcher[] {
				status().isUnauthorized(),
				header().doesNotExist("Retry-After"),
				content().string("{\"code\":\"LOGIN_FAILED\",\"message\":\"이메일 또는 비밀번호를 확인해 주세요.\"}") };
	}

	private static ResultMatcher[] limited() {
		return new ResultMatcher[] {
				status().isTooManyRequests(),
				result -> assertThat(Integer.parseInt(result.getResponse().getHeader("Retry-After"))).isBetween(1, 900),
				jsonPath("$.code").value("TOO_MANY_LOGIN_ATTEMPTS"),
				jsonPath("$.message").value("로그인 시도 횟수를 초과했습니다. 잠시 후 다시 시도해 주세요."),
				jsonPath("$.length()").value(2) };
	}

}
