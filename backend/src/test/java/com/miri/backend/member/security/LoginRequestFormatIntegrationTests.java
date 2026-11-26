package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * 로그인 자격 증명은 폼 본문으로만 받는다. 실제 Tomcat이 쿼리와 본문을 함께 파싱하는 동작을 확인한다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class LoginRequestFormatIntegrationTests {

	/** 실제 API가 없는 보호 경로. 미인증이면 401, 인증과 인가를 통과하면 404다. */
	private static final String PROTECTED = "/api/test/protected";

	private static final String FORM = "application/x-www-form-urlencoded";

	private static final String CREDENTIALS = "email=kim%40example.com&password=correct-password";

	private static final String INVALID_INPUT = "{\"code\":\"INVALID_INPUT\",\"message\":\"입력값을 확인해 주세요.\"}";

	private static final String UNSUPPORTED_MEDIA_TYPE = "{\"code\":\"UNSUPPORTED_MEDIA_TYPE\",\"message\":\"요청을 처리할 수 없습니다.\"}";

	private static final String LOGIN_FAILED = "{\"code\":\"LOGIN_FAILED\",\"message\":\"이메일 또는 비밀번호를 확인해 주세요.\"}";

	private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

	private String csrfHeader;

	private String csrfToken;

	@LocalServerPort
	private int port;

	@Autowired
	private SignupService signupService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@BeforeEach
	void setUp() throws Exception {
		signupService.signup("kim@example.com", "correct-password", "kim");
		HttpResponse<String> csrf = send(request("/api/auth/csrf").GET());
		csrfHeader = JsonPath.read(csrf.body(), "$.headerName");
		csrfToken = JsonPath.read(csrf.body(), "$.token");
	}

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@ParameterizedTest
	@ValueSource(strings = { FORM, "application/x-www-form-urlencoded;charset=UTF-8" })
	void logsInWithFormBody(String contentType) throws Exception {
		HttpResponse<String> response = login("", contentType, CREDENTIALS);

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(isLoggedIn()).isTrue();
	}

	@Test
	void rejectsCredentialsInQuery() throws Exception {
		assertRejectedAsInvalidInput(login("?" + CREDENTIALS, FORM, ""));
	}

	@Test
	void rejectsJsonBodyWithCredentialsInQuery() throws Exception {
		assertRejectedAsInvalidInput(login("?" + CREDENTIALS, "application/json",
				"{\"email\":\"kim@example.com\",\"password\":\"correct-password\"}"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "?password=correct-password", "?" + CREDENTIALS })
	void rejectsQueryCombinedWithFormBody(String query) throws Exception {
		assertRejectedAsInvalidInput(login(query, FORM, "email=kim%40example.com&password=wrong-password"));
	}

	// 빈 값은 Content-Type 헤더가 없는 요청이다.
	@ParameterizedTest
	@ValueSource(strings = { "", "application/json", "multipart/form-data; boundary=x", "text/plain", "invalid" })
	void rejectsUnsupportedContentType(String contentType) throws Exception {
		HttpResponse<String> response = login("", contentType, CREDENTIALS);

		assertThat(response.statusCode()).isEqualTo(415);
		assertThat(response.body()).isEqualTo(UNSUPPORTED_MEDIA_TYPE);
		assertThat(isLoggedIn()).isFalse();
	}

	@Test
	void doesNotCountRejectedRequestsAsLoginFailures() throws Exception {
		for (int i = 0; i < 6; i++) {
			assertThat(login("?email=kim%40example.com&password=wrong-password", FORM, "").statusCode()).isEqualTo(400);
			assertThat(login("", "application/json", "email=kim%40example.com&password=wrong-password").statusCode())
					.isEqualTo(415);
		}

		assertThat(login("", FORM, CREDENTIALS).statusCode()).isEqualTo(200);
	}

	@Test
	void stillRequiresCsrfTokenBeforeFormatCheck() throws Exception {
		csrfToken = "invalid";

		assertThat(login("?" + CREDENTIALS, FORM, "").statusCode()).isEqualTo(403);
	}

	// Form Login은 이메일 앞뒤의 제어 문자를 지우지만, 가입과 같이 잘못된 이메일로 처리한다.
	@ParameterizedTest
	@ValueSource(strings = { "%00kim%40example.com", "kim%40example.com%01", "%1Bkim%40example.com",
			"%1Ckim%40example.com", "kim%40example.com%7F" })
	void rejectsEmailWithControlCharacters(String email) throws Exception {
		HttpResponse<String> response = login("", FORM, "email=" + email + "&password=correct-password");

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat(response.body()).isEqualTo(LOGIN_FAILED);
		assertThat(isLoggedIn()).isFalse();
	}

	private void assertRejectedAsInvalidInput(HttpResponse<String> response) throws Exception {
		assertThat(response.statusCode()).isEqualTo(400);
		assertThat(response.body()).isEqualTo(INVALID_INPUT);
		assertThat(isLoggedIn()).isFalse();
	}

	private boolean isLoggedIn() throws Exception {
		return send(request(PROTECTED).GET()).statusCode() == 404;
	}

	private HttpResponse<String> login(String query, String contentType, String body) throws Exception {
		HttpRequest.Builder request = request("/api/auth/login" + query).header(csrfHeader, csrfToken)
				.POST(BodyPublishers.ofString(body));
		if (!contentType.isEmpty()) {
			request.header("Content-Type", contentType);
		}
		return send(request);
	}

	private HttpRequest.Builder request(String path) {
		return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
	}

	private HttpResponse<String> send(HttpRequest.Builder request) throws Exception {
		return client.send(request.build(), BodyHandlers.ofString());
	}

}
