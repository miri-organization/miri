package com.miri.backend.activity;

import static com.miri.backend.ExpectedActorRequests.EXPECTED_ACTOR_HEADER;
import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.service.SignupService;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * 실제 Tomcat에서 세션 로그인과 CSRF를 거쳐 공지, 복귀 시각 변경, 내 활동을 확인한다(공지·내 활동 정책).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class ActivityFlowIntegrationTests {

	private static final String PASSWORD = "correct-password";

	@LocalServerPort
	private int port;

	@Autowired
	private SignupService signupService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private RecruitmentFixture fixture;

	@BeforeEach
	void setUp() {
		fixture = new RecruitmentFixture(jdbcTemplate);
		OrderTestData.catalog(jdbcTemplate);
		signupService.signup("kim@example.com", PASSWORD, "kim");
		signupService.signup("lee@example.com", PASSWORD, "lee");
		signupService.signup("choi@example.com", PASSWORD, "choi");
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 작성 → 주문 → 공지 → 마감 → 복귀 시각 변경 → 내 활동 → 취소 후 내 활동
	@Test
	void runsNoticeReturnAndActivityFlow() throws Exception {
		Session host = login("kim@example.com");
		Session lee = login("lee@example.com");
		Session choi = login("choi@example.com");
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
		String body = "{\"title\":\"커피 사러 가요\",\"cafeId\":1,\"pickupPlace\":\"AI공학관\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":6}"
				.formatted(deadline, deadline.plusMinutes(30));
		HttpResponse<String> created = host.send("POST", "/api/recruitments", body);
		assertThat(created.statusCode()).isEqualTo(201);
		long id = ((Number) JsonPath.read(created.body(), "$.recruitmentId")).longValue();
		ok(lee.send("PUT", path(id, "/participations/me"), order(item(101, 2))));

		ok(host.send("PUT", path(id, "/notice"), "{\"body\":\"2층 로비에서 만나요\"}"));
		assertThat((String) JsonPath.read(ok(lee.send("GET", path(id, ""), null)), "$.notice.body"))
				.isEqualTo("2층 로비에서 만나요");
		assertThat(JsonPath.<Object>read(ok(choi.send("GET", path(id, ""), null)), "$.notice")).isNull();
		assertThat(status(lee.send("PUT", path(id, "/notice"), "{\"body\":\"참여자 공지\"}"))).isEqualTo(403);

		ok(host.send("POST", path(id, "/close"), null));
		OffsetDateTime later = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusHours(1).truncatedTo(ChronoUnit.SECONDS);
		String changed = ok(host.send("PATCH", path(id, "/expected-return"),
				"{\"expectedReturnAt\":\"%s\"}".formatted(later)));
		assertThat((String) JsonPath.read(changed, "$.status")).isEqualTo("CLOSED");

		String joined = ok(lee.send("GET", "/api/members/me/recruitments?relation=joined&bucket=ongoing", null));
		assertThat((List<Integer>) JsonPath.read(joined, "$.items[*].recruitmentId")).containsExactly((int) id);
		assertThat((Integer) JsonPath.read(joined, "$.items[0].myQuantity")).isEqualTo(2);
		assertThat(joined).doesNotContain("example.com").doesNotContain("로비");
		String hosted = ok(host.send("GET", "/api/members/me/recruitments?relation=hosted&bucket=ongoing", null));
		assertThat((Integer) JsonPath.read(hosted, "$.items[0].myQuantity")).isZero();
		assertThat((List<?>) JsonPath.read(ok(choi.send("GET", "/api/members/me/recruitments", null)), "$.items")).isEmpty();

		ok(host.send("POST", path(id, "/cancel"), "{\"reason\":\"카페 휴무\"}"));
		assertThat(status(host.send("PUT", path(id, "/notice"), "{\"body\":\"다시\"}"))).isEqualTo(409);
		String cancelled = ok(lee.send("GET", "/api/members/me/recruitments?bucket=cancelled", null));
		assertThat((List<Integer>) JsonPath.read(cancelled, "$.items[*].recruitmentId")).containsExactly((int) id);
		assertThat((Integer) JsonPath.read(cancelled, "$.counts.ongoing")).isZero();
		assertThat((String) JsonPath.read(ok(lee.send("GET", path(id, ""), null)), "$.notice.body"))
				.isEqualTo("2층 로비에서 만나요");
	}

	private static String path(long id, String suffix) {
		return "/api/recruitments/" + id + suffix;
	}

	private static String ok(HttpResponse<String> response) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
		return response.body();
	}

	private static int status(HttpResponse<String> response) {
		return response.statusCode();
	}

	private Session login(String email) throws Exception {
		Session session = new Session();
		session.refreshCsrf();
		HttpResponse<String> login = session.client.send(session.request("/api/auth/login")
				.header(session.csrfHeader, session.csrfToken)
				.header("Content-Type", "application/x-www-form-urlencoded")
				.POST(BodyPublishers.ofString("email=" + email.replace("@", "%40") + "&password=" + PASSWORD)).build(),
				BodyHandlers.ofString());
		assertThat(login.statusCode()).isEqualTo(200);
		session.memberId = JsonPath.<Number>read(login.body(), "$.memberId").longValue();
		// 로그인하면 세션이 바뀌므로 CSRF 토큰을 다시 받는다.
		session.refreshCsrf();
		return session;
	}

	private final class Session {

		private final HttpClient client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();

		private long memberId;

		private String csrfHeader;

		private String csrfToken;

		void refreshCsrf() throws Exception {
			HttpResponse<String> csrf = client.send(request("/api/auth/csrf").GET().build(), BodyHandlers.ofString());
			csrfHeader = JsonPath.read(csrf.body(), "$.headerName");
			csrfToken = JsonPath.read(csrf.body(), "$.token");
		}

		HttpResponse<String> send(String method, String path, String body) throws Exception {
			HttpRequest.Builder builder = request(path).header(csrfHeader, csrfToken)
					.header(EXPECTED_ACTOR_HEADER, Long.toString(memberId));
			if (body == null) {
				builder.method(method, BodyPublishers.noBody());
			}
			else {
				builder.header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body));
			}
			return client.send(builder.build(), BodyHandlers.ofString());
		}

		HttpRequest.Builder request(String path) {
			return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
		}

	}

}
