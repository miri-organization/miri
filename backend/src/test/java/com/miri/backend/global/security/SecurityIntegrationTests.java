package com.miri.backend.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.domain.LocalCredential;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;

import jakarta.servlet.ServletContext;

/**
 * MockMvc로 확인할 수 없는 실제 서버의 세션 쿠키, 오류 처리와 전체 애플리케이션 구성을 검증한다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class SecurityIntegrationTests {

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private ApplicationContext applicationContext;

	@Autowired
	private ServletContext servletContext;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Test
	void doesNotCreateDefaultUser() {
		assertThat(applicationContext.getBeanNamesForType(UserDetailsService.class)).isEmpty();
	}

	@Test
	void expiresIdleSessionAfterThirtyMinutes() {
		assertThat(servletContext.getSessionTimeout()).isEqualTo(30);
	}

	@Test
	void issuesSessionCookieWithHttpOnlyAndSameSiteLax() throws Exception {
		String cookie = send(get("/api/auth/csrf")).headers().firstValue("Set-Cookie").orElseThrow();

		assertThat(cookie).startsWith("JSESSIONID=").contains("HttpOnly").contains("SameSite=Lax");
		// 테스트는 HTTP 환경이므로 Secure를 적용하지 않는다.
		assertThat(cookie).doesNotContain("Secure");
	}

	@Test
	void verifiesCsrfTokenWithSessionCookie() throws Exception {
		HttpResponse<String> csrf = send(get("/api/auth/csrf"));
		String cookie = csrf.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];
		String headerName = JsonPath.read(csrf.body(), "$.headerName");
		String token = JsonPath.read(csrf.body(), "$.token");

		HttpResponse<String> withCookie = send(post("/api/test").header("Cookie", cookie).header(headerName, token));
		HttpResponse<String> withoutCookie = send(post("/api/test").header(headerName, token));

		// CSRF 검증을 통과하면 인증 단계에서 401, 통과하지 못하면 403이다.
		assertThat(withCookie.statusCode()).isEqualTo(401);
		assertThat(withoutCookie.statusCode()).isEqualTo(403);
	}

	@Test
	void returnsJsonWithoutSessionCookieToAnonymousRequest() throws Exception {
		HttpResponse<String> response = send(get("/api/test").header("Accept", "text/html"));

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.headers().firstValue("Content-Type").orElseThrow()).startsWith("application/json");
		assertThat(response.headers().firstValue("Set-Cookie")).isEmpty();
		assertThat(JsonPath.<String>read(response.body(), "$.message")).isEqualTo("로그인 후 이용할 수 있습니다.");
	}

	@Test
	void keepsOriginalStatusOfContainerErrorDispatch() throws Exception {
		HttpResponse<String> response = send(get("/api/auth/csrf").header("Accept", "application/xml"));

		assertThat(response.statusCode()).isEqualTo(406);
	}

	@Test
	void doesNotOpenErrorPathToDirectRequest() throws Exception {
		assertThat(send(get("/error")).statusCode()).isEqualTo(401);
	}

	@Test
	@Transactional
	void storesOnlyPasswordHash() {
		String rawPassword = "correct-password";
		Member member = memberRepository.save(Member.create("kim@example.com", "kim"));
		localCredentialRepository.saveAndFlush(LocalCredential.create(member, passwordEncoder.encode(rawPassword)));

		String stored = jdbcTemplate.queryForObject("select password_hash from local_credential where member_id = ?",
				String.class, member.getId());

		assertThat(stored).startsWith("{bcrypt}").doesNotContain(rawPassword);
		assertThat(passwordEncoder.matches(rawPassword, stored)).isTrue();
	}

	private HttpRequest.Builder get(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET();
	}

	private HttpRequest.Builder post(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).POST(BodyPublishers.noBody());
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		return client.send(request.build(), BodyHandlers.ofString());
	}

}
