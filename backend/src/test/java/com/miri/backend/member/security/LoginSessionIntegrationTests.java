package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.member.service.SignupService;

/**
 * 실제 Tomcat 세션과 쿠키로 로그인부터 로그아웃까지 확인한다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class LoginSessionIntegrationTests {

	/** 실제 API가 없는 보호 경로. 미인증이면 401, 인증과 인가를 통과하면 404다. */
	private static final String PROTECTED = "/api/test/protected";

	private final HttpClient client = HttpClient.newHttpClient();

	@LocalServerPort
	private int port;

	@Autowired
	private SignupService signupService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@BeforeEach
	void setUp() {
		signupService.signup("kim@example.com", "correct-password", "kim");
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void replacesSessionCookieOnLogin() throws Exception {
		Browser browser = new Browser();
		browser.fetchCsrf();
		String before = browser.cookie;

		HttpResponse<String> response = browser.login();

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(setCookie(response)).hasValueSatisfying(
				cookie -> assertThat(cookie).contains("HttpOnly").contains("SameSite=Lax"));
		assertThat(browser.cookie).isNotEqualTo(before);
		assertThat(browser.get(PROTECTED).statusCode()).isEqualTo(404);
		// 로그인 전 세션 ID를 알고 있어도 사용할 수 없다.
		browser.cookie = before;
		assertThat(browser.get(PROTECTED).statusCode()).isEqualTo(401);
	}

	@Test
	void logsOutOnlyCurrentSession() throws Exception {
		Browser first = loggedInBrowser();
		Browser second = loggedInBrowser();
		String firstCookie = first.cookie;
		first.fetchCsrf();

		HttpResponse<String> response = first.post("/api/auth/logout", "");

		assertThat(response.statusCode()).isEqualTo(204);
		assertThat(response.body()).isEmpty();
		assertThat(setCookie(response)).hasValueSatisfying(
				cookie -> assertThat(cookie).startsWith("JSESSIONID=;").contains("Expires=Thu, 01 Jan 1970").contains("Path=/"));
		first.cookie = firstCookie;
		assertThat(first.get(PROTECTED).statusCode()).isEqualTo(401);
		assertThat(second.get(PROTECTED).statusCode()).isEqualTo(404);
	}

	@Test
	void issuesNewCsrfTokenAfterLogoutAndLogsInAgain() throws Exception {
		Browser browser = loggedInBrowser();
		browser.fetchCsrf();
		String oldToken = browser.token;
		browser.post("/api/auth/logout", "");

		// 로그아웃 전 토큰은 새 세션에서 사용할 수 없다.
		browser.fetchCsrf();
		String newToken = browser.token;
		browser.token = oldToken;
		assertThat(browser.login().statusCode()).isEqualTo(403);

		browser.token = newToken;
		assertThat(browser.login().statusCode()).isEqualTo(200);
		assertThat(browser.get(PROTECTED).statusCode()).isEqualTo(404);
	}

	private Browser loggedInBrowser() throws Exception {
		Browser browser = new Browser();
		browser.fetchCsrf();
		assertThat(browser.login().statusCode()).isEqualTo(200);
		return browser;
	}

	private static Optional<String> setCookie(HttpResponse<String> response) {
		return response.headers().firstValue("Set-Cookie");
	}

	private class Browser {

		private String cookie;

		private String headerName;

		private String token;

		void fetchCsrf() throws Exception {
			HttpResponse<String> response = get("/api/auth/csrf");
			headerName = JsonPath.read(response.body(), "$.headerName");
			token = JsonPath.read(response.body(), "$.token");
		}

		HttpResponse<String> login() throws Exception {
			return post("/api/auth/login", "email=" + URLEncoder.encode("kim@example.com", StandardCharsets.UTF_8)
					+ "&password=correct-password");
		}

		HttpResponse<String> get(String path) throws Exception {
			return send(request(path).GET());
		}

		HttpResponse<String> post(String path, String form) throws Exception {
			return send(request(path).header("Content-Type", "application/x-www-form-urlencoded")
					.header(headerName, token)
					.POST(BodyPublishers.ofString(form)));
		}

		private HttpRequest.Builder request(String path) {
			HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
			if (cookie != null) {
				request.header("Cookie", cookie);
			}
			return request;
		}

		private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
			HttpResponse<String> response = client.send(request.build(), BodyHandlers.ofString());
			setCookie(response).ifPresent(value -> cookie = value.split(";")[0]);
			return response;
		}

	}

}
