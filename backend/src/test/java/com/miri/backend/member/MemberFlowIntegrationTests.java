package com.miri.backend.member;

import static com.miri.backend.ExpectedActorRequests.EXPECTED_ACTOR_HEADER;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublisher;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.AfterEach;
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

/**
 * 실제 서버와 쿠키를 사용하여 회원가입부터 로그아웃까지 하나의 흐름으로 확인한다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class MemberFlowIntegrationTests {

	private static final String JSON = "application/json";

	private static final String FORM = "application/x-www-form-urlencoded";

	private final CookieManager cookies = new CookieManager();

	private final HttpClient client = HttpClient.newBuilder().cookieHandler(cookies).build();

	private String csrfHeader;

	private String csrfToken;

	@LocalServerPort
	private int port;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void signsUpLogsInChangesNicknameAndLogsOut() throws Exception {
		fetchCsrf();

		HttpResponse<String> signup = send("POST", "/api/auth/signup", JSON,
				"{\"email\":\"Kim@Example.com\",\"password\":\"correct-password\",\"nickname\":\"kim\"}");
		assertThat(signup.statusCode()).isEqualTo(201);
		Integer memberId = JsonPath.read(signup.body(), "$.memberId");
		// 가입만으로는 로그인되지 않는다.
		assertThat(get("/api/members/me").statusCode()).isEqualTo(401);

		HttpResponse<String> login = send("POST", "/api/auth/login", FORM,
				"email=kim%40example.com&password=correct-password");
		assertThat(login.statusCode()).isEqualTo(200);
		assertThat(JsonPath.<Integer>read(login.body(), "$.memberId")).isEqualTo(memberId);
		// 로그인 전 토큰은 사용할 수 없다.
		assertThat(changeNickname(memberId).statusCode()).isEqualTo(403);
		fetchCsrf();

		assertMe(memberId, "kim");
		assertThat(changeNickname(memberId).statusCode()).isEqualTo(200);
		assertMe(memberId, "NewKim");

		String sessionCookie = cookies.getCookieStore().getCookies().getFirst().toString();
		HttpResponse<String> logout = send("POST", "/api/auth/logout", FORM, "");
		assertThat(logout.statusCode()).isEqualTo(204);
		assertThat(cookies.getCookieStore().getCookies()).isEmpty();
		assertThat(get("/api/members/me").statusCode()).isEqualTo(401);

		// 쿠키를 보관해 두었더라도 무효화된 세션은 사용할 수 없다.
		HttpResponse<String> reused = HttpClient.newHttpClient().send(
				request("/api/members/me").header("Cookie", sessionCookie).GET().build(), BodyHandlers.ofString());
		assertThat(reused.statusCode()).isEqualTo(401);
	}

	private void assertMe(Integer memberId, String nickname) throws Exception {
		HttpResponse<String> me = get("/api/members/me");
		assertThat(me.statusCode()).isEqualTo(200);
		assertThat(me.body()).isEqualTo("{\"memberId\":%d,\"email\":\"kim@example.com\",\"emailVerified\":false,"
				.formatted(memberId) + "\"nickname\":\"" + nickname + "\"}");
	}

	private HttpResponse<String> changeNickname(int memberId) throws Exception {
		HttpRequest.Builder request = request("/api/members/me/nickname").header("Content-Type", JSON)
				.header(csrfHeader, csrfToken).header(EXPECTED_ACTOR_HEADER, Integer.toString(memberId))
				.method("PATCH", BodyPublishers.ofString("{\"nickname\":\"NewKim\"}"));
		return client.send(request.build(), BodyHandlers.ofString());
	}

	private void fetchCsrf() throws Exception {
		HttpResponse<String> response = get("/api/auth/csrf");
		assertThat(response.statusCode()).isEqualTo(200);
		csrfHeader = JsonPath.read(response.body(), "$.headerName");
		csrfToken = JsonPath.read(response.body(), "$.token");
	}

	private HttpResponse<String> get(String path) throws Exception {
		return client.send(request(path).GET().build(), BodyHandlers.ofString());
	}

	private HttpResponse<String> send(String method, String path, String contentType, String body) throws Exception {
		BodyPublisher publisher = BodyPublishers.ofString(body);
		return client.send(request(path).header("Content-Type", contentType).header(csrfHeader, csrfToken)
				.method(method, publisher).build(), BodyHandlers.ofString());
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
	}

}
