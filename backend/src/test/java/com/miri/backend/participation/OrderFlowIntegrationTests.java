package com.miri.backend.participation;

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
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * 실제 Tomcat에서 세션 로그인과 CSRF를 거쳐 모집 작성 → 주문 → 조회 → 마감까지 이어지는 흐름을 확인한다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class OrderFlowIntegrationTests {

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
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void runsOrderFlowWithSessionsAndCsrf() throws Exception {
		Session host = login("kim@example.com");
		Session participant = login("lee@example.com");
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
		String recruitment = "{\"title\":\"커피 사러 가요\",\"cafeId\":1,\"pickupPlace\":\"AI공학관\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":6}"
				.formatted(deadline, deadline.plusMinutes(30));
		HttpResponse<String> created = host.send("POST", "/api/recruitments", recruitment);
		assertThat(created.statusCode()).isEqualTo(201);
		long id = ((Number) JsonPath.read(created.body(), "$.recruitmentId")).longValue();

		HttpResponse<String> ordered = participant.send("PUT", "/api/recruitments/" + id + "/participations/me",
				order(item(100, 2, 5001), item(101, 1)));
		assertThat(ordered.statusCode()).isEqualTo(200);
		assertThat((Integer) JsonPath.read(ordered.body(), "$.expectedAmount")).isEqualTo(7000);

		assertThat(participant.send("GET", "/api/recruitments/" + id + "/participations/me", null).statusCode())
				.isEqualTo(200);
		assertThat(participant.send("GET", "/api/recruitments/" + id + "/orders", null).statusCode()).isEqualTo(403);
		HttpResponse<String> orders = host.send("GET", "/api/recruitments/" + id + "/orders", null);
		assertThat(orders.statusCode()).isEqualTo(200);
		assertThat((String) JsonPath.read(orders.body(), "$.participants[0].nickname")).isEqualTo("lee");
		assertThat(orders.body()).doesNotContain("example.com");
		HttpResponse<String> detail = participant.send("GET", "/api/recruitments/" + id, null);
		assertThat((String) JsonPath.read(detail.body(), "$.viewerRole")).isEqualTo("PARTICIPANT");
		assertThat((Integer) JsonPath.read(detail.body(), "$.orderedQuantity")).isEqualTo(3);

		assertThat(host.send("POST", "/api/recruitments/" + id + "/close", null).statusCode()).isEqualTo(200);
		HttpResponse<String> afterClose = participant.send("PUT", "/api/recruitments/" + id + "/participations/me",
				order(item(101, 1)));
		assertThat(afterClose.statusCode()).isEqualTo(409);
		assertThat(afterClose.body()).contains("RECRUITMENT_NOT_OPEN");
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
