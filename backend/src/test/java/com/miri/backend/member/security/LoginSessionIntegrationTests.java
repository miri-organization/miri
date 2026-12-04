package com.miri.backend.member.security;

import static com.miri.backend.ExpectedActorRequests.EXPECTED_ACTOR_HEADER;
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
 *
 * CSRF 토큰 교체 테스트는 프론트엔드 공통 API 계층의 계정 경계가 기대는 서버 동작을 고정한다.
 * 프론트엔드는 토큰을 받은 뒤 회원을 확인해 토큰 소유자로 기록하고, 다른 탭의 로그인·로그아웃으로
 * 세션이 바뀌면 이전 토큰이 거부된다는 전제로 다른 계정에 쓰기를 보내지 않는다(frontend/src/api/client.ts).
 * 토큰 저장소나 세션 인증 전략을 바꿔 이 테스트가 실패하면 프론트엔드의 계정 경계도 함께 다시 검토해야 한다.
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

	private Long kimId;

	private Long leeId;

	@BeforeEach
	void setUp() {
		kimId = signupService.signup("kim@example.com", "correct-password", "kim").getId();
		leeId = signupService.signup("lee@example.com", "lee-password", "lee").getId();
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

	@Test
	void rejectsPreviousMemberTokenAfterReLoginAsAnotherMemberWithoutLogout() throws Exception {
		Browser browser = loggedInBrowser();
		browser.fetchCsrf();
		String tokenOfKim = browser.token;

		// 같은 브라우저의 다른 탭이 로그아웃 없이 다른 계정으로 로그인한다.
		browser.fetchCsrf();
		assertThat(browser.login("lee@example.com", "lee-password").statusCode()).isEqualTo(200);
		assertThat(JsonPath.<Integer>read(browser.get("/api/members/me").body(), "$.memberId").longValue()).isEqualTo(leeId);

		HttpResponse<String> stale = browser.patchNickname(tokenOfKim, kimId.toString(), "hijack");

		assertThat(stale.statusCode()).isEqualTo(403);
		assertThat(JsonPath.<String>read(stale.body(), "$.code")).isEqualTo("INVALID_CSRF_TOKEN");
		assertThat(nicknameOf(leeId)).isEqualTo("lee");
		assertThat(nicknameOf(kimId)).isEqualTo("kim");
	}

	@Test
	void rejectsPreLogoutAndPreLoginTokensAfterAnotherMemberLogsIn() throws Exception {
		Browser browser = loggedInBrowser();
		browser.fetchCsrf();
		String tokenOfKim = browser.token;
		assertThat(browser.post("/api/auth/logout", "").statusCode()).isEqualTo(204);

		// 로그아웃 뒤 비로그인 세션에서 받은 토큰으로 다른 계정이 로그인한다.
		browser.fetchCsrf();
		String guestToken = browser.token;
		assertThat(browser.login("lee@example.com", "lee-password").statusCode()).isEqualTo(200);

		assertThat(browser.patchNickname(tokenOfKim, kimId.toString(), "hijack").statusCode()).isEqualTo(403);
		assertThat(browser.patchNickname(guestToken, "guest", "hijack").statusCode()).isEqualTo(403);
		assertThat(nicknameOf(leeId)).isEqualTo("lee");
	}

	@Test
	void keepsEarlierTokenValidWhenAnotherTabFetchesTokenInSameSession() throws Exception {
		Browser browser = loggedInBrowser();
		browser.fetchCsrf();
		String first = browser.token;
		// 다른 탭이 같은 세션에서 토큰을 다시 받는다. 응답 값은 매번 달라도(마스킹) 같은 세션의 토큰이다.
		browser.fetchCsrf();
		String second = browser.token;

		assertThat(browser.patchNickname(first, kimId.toString(), "alphaone").statusCode()).isEqualTo(200);
		assertThat(browser.patchNickname(second, kimId.toString(), "alphatwo").statusCode()).isEqualTo(200);
	}

	@Test
	void rejectsTokenOfEarlierPeriodOfSameMember() throws Exception {
		Browser browser = loggedInBrowser();
		browser.fetchCsrf();
		String earlier = browser.token;
		browser.post("/api/auth/logout", "");

		// 같은 계정으로 다시 로그인해도 이전 인증 구간의 토큰은 통과하지 않는다.
		browser.fetchCsrf();
		browser.login("kim@example.com", "correct-password");

		assertThat(browser.patchNickname(earlier, kimId.toString(), "again").statusCode()).isEqualTo(403);
	}

	private String nicknameOf(Long memberId) {
		return memberRepository.findById(memberId).orElseThrow().getNickname();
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
			return login("kim@example.com", "correct-password");
		}

		HttpResponse<String> login(String email, String password) throws Exception {
			return post("/api/auth/login", "email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password="
					+ URLEncoder.encode(password, StandardCharsets.UTF_8));
		}

		/** 다른 탭이 보관하던 토큰과 계정으로 보호 쓰기를 보낸다. */
		HttpResponse<String> patchNickname(String csrfToken, String expectedActor, String nickname) throws Exception {
			return send(request("/api/members/me/nickname").header("Content-Type", "application/json")
					.header(headerName, csrfToken).header(EXPECTED_ACTOR_HEADER, expectedActor)
					.method("PATCH", BodyPublishers.ofString("{\"nickname\":\"" + nickname + "\"}")));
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
