package com.miri.backend.purchase;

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
 * 실제 Tomcat에서 세션 로그인과 CSRF를 거쳐 모집 작성부터 픽업 완료까지의 구매 흐름을 확인한다(구매 정책).
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class PurchaseFlowIntegrationTests {

	private static final String PASSWORD = "correct-password";

	@LocalServerPort
	private int port;

	@Autowired
	private SignupService signupService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private RecruitmentFixture fixture;

	private Session host;

	private Session lee;

	private Session park;

	@BeforeEach
	void setUp() throws Exception {
		fixture = new RecruitmentFixture(jdbcTemplate);
		OrderTestData.catalog(jdbcTemplate);
		signupService.signup("kim@example.com", PASSWORD, "kim");
		signupService.signup("lee@example.com", PASSWORD, "lee");
		signupService.signup("park@example.com", PASSWORD, "park");
		host = login("kim@example.com");
		lee = login("lee@example.com");
		park = login("park@example.com");
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 주문 → 마감 → 구매 시작 → 일괄 반영 → 예외 수정 → 금액 → 확정 → 참여자 확인 → 픽업 완료
	@Test
	void runsPurchaseFlowFromOrderToPickup() throws Exception {
		long id = createRecruitment();
		ok(lee.send("PUT", path(id, "/participations/me"), order(item(100, 2, 5000), item(101, 1))));
		ok(park.send("PUT", path(id, "/participations/me"), order(item(101, 2))));
		ok(host.send("PUT", path(id, "/participations/me"), order(item(101, 1))));
		ok(host.send("POST", path(id, "/close"), null));

		String started = ok(host.send("POST", path(id, "/purchase/start"), null));
		assertThat((String) JsonPath.read(started, "$.status")).isEqualTo("PURCHASING");
		String sheet = ok(host.send("GET", path(id, "/purchase"), null));
		assertThat(sheet).doesNotContain("example.com");
		long leeParticipation = longAt(sheet, "$.participants[0].participationId");
		long parkParticipation = longAt(sheet, "$.participants[1].participationId");
		long parkItem = longAt(sheet, "$.participants[1].items[0].orderItemId");
		assertThat(status(lee.send("GET", path(id, "/purchase"), null))).isEqualTo(403);

		ok(host.send("POST", path(id, "/purchase/apply-all"), "{\"overwrite\":false}"));
		ok(host.send("PATCH", path(id, "/purchase/items"),
				"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":1,\"shortageReason\":\"품절\"}]}".formatted(parkItem)));
		String amounts = ok(host.send("PATCH", path(id, "/purchase/amounts"),
				"{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":6000},{\"participationId\":%d,\"requestedAmount\":3000}]}"
						.formatted(leeParticipation, parkParticipation)));
		assertThat((List<?>) JsonPath.read(amounts, "$.blockers")).isEmpty();
		assertThat(JsonPath.<Object>read(ok(lee.send("GET", path(id, "/participations/me"), null)), "$.purchase")).isNull();

		String confirmed = ok(host.send("POST", path(id, "/purchase/confirm"), null));
		assertThat((String) JsonPath.read(confirmed, "$.status")).isEqualTo("PURCHASE_CONFIRMED");

		String parkOrder = ok(park.send("GET", path(id, "/participations/me"), null));
		assertThat((Integer) JsonPath.read(parkOrder, "$.purchase.items[0].actualQuantity")).isEqualTo(1);
		assertThat((String) JsonPath.read(parkOrder, "$.purchase.items[0].result")).isEqualTo("PARTIAL");
		assertThat((Integer) JsonPath.read(parkOrder, "$.purchase.requestedAmount")).isEqualTo(3000);
		assertThat(parkOrder).doesNotContain("lee").doesNotContain("participationId").doesNotContain("example.com");
		assertThat((Integer) JsonPath.read(ok(lee.send("GET", path(id, "/participations/me"), null)),
				"$.purchase.requestedAmount")).isEqualTo(6000);
		assertThat(status(host.send("PATCH", path(id, "/purchase/amounts"),
				"{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":1}]}".formatted(leeParticipation))))
				.isEqualTo(409);

		String completed = ok(host.send("POST", path(id, "/complete"), null));
		assertThat((String) JsonPath.read(completed, "$.status")).isEqualTo("COMPLETED");
		assertThat((Boolean) JsonPath.read(completed, "$.nothingToDeliver")).isFalse();
		String detail = ok(park.send("GET", "/api/recruitments/" + id, null));
		assertThat((String) JsonPath.read(detail, "$.status")).isEqualTo("COMPLETED");
		assertThat((String) JsonPath.read(detail, "$.completedAt")).isNotNull();
	}

	// BP-16, 보완 2: 담당자 음료만 구매하면 참여자는 자동 0원으로 확정되고, 같은 완료 API로 "전달할 음료 없음" 종료한다.
	@Test
	void endsWithNothingToDeliverWhenOnlyHostDrinkPurchased() throws Exception {
		long id = createRecruitment();
		ok(lee.send("PUT", path(id, "/participations/me"), order(item(101, 2))));
		ok(host.send("PUT", path(id, "/participations/me"), order(item(101, 1))));
		ok(host.send("POST", path(id, "/close"), null));
		String sheet = ok(host.send("POST", path(id, "/purchase/start"), null));
		sheet = ok(host.send("GET", path(id, "/purchase"), null));
		long leeItem = longAt(sheet, "$.participants[0].items[0].orderItemId");
		long hostItem = longAt(sheet, "$.participants[1].items[0].orderItemId");

		String recorded = ok(host.send("PATCH", path(id, "/purchase/items"),
				"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":0,\"shortageReason\":\"품절\"},{\"orderItemId\":%d,\"actualQuantity\":1}]}"
						.formatted(leeItem, hostItem)));
		assertThat((Integer) JsonPath.read(recorded, "$.participants[0].requestedAmount")).isZero();
		assertThat((List<?>) JsonPath.read(recorded, "$.blockers")).isEmpty();

		String confirmed = ok(host.send("POST", path(id, "/purchase/confirm"), null));
		assertThat((Boolean) JsonPath.read(confirmed, "$.nothingToDeliver")).isTrue();
		String leeOrder = ok(lee.send("GET", path(id, "/participations/me"), null));
		assertThat((String) JsonPath.read(leeOrder, "$.purchase.items[0].result")).isEqualTo("NOT_PURCHASED");
		assertThat((Integer) JsonPath.read(leeOrder, "$.purchase.requestedAmount")).isZero();

		String completed = ok(host.send("POST", path(id, "/complete"), null));
		assertThat((String) JsonPath.read(completed, "$.status")).isEqualTo("COMPLETED");
		assertThat((Boolean) JsonPath.read(completed, "$.nothingToDeliver")).isTrue();
	}

	// 전부 미구매이면 확정할 수 없고 PURCHASING 취소로 종료한다(BP-16).
	@Test
	void cancelsInsteadOfConfirmingWhenNothingPurchased() throws Exception {
		long id = createRecruitment();
		ok(lee.send("PUT", path(id, "/participations/me"), order(item(101, 1))));
		ok(host.send("POST", path(id, "/close"), null));
		ok(host.send("POST", path(id, "/purchase/start"), null));
		long leeItem = longAt(ok(host.send("GET", path(id, "/purchase"), null)), "$.participants[0].items[0].orderItemId");
		ok(host.send("PATCH", path(id, "/purchase/items"),
				"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":0,\"shortageReason\":\"휴무\"}]}".formatted(leeItem)));

		HttpResponse<String> confirm = host.send("POST", path(id, "/purchase/confirm"), null);
		assertThat(confirm.statusCode()).isEqualTo(409);
		assertThat(confirm.body()).contains("NOTHING_PURCHASED");
		String cancelled = ok(host.send("POST", path(id, "/cancel"),
				"{\"reason\":\"카페 휴무\",\"confirmNoPurchase\":true}"));
		assertThat((String) JsonPath.read(cancelled, "$.status")).isEqualTo("CANCELLED");
		assertThat(JsonPath.<Object>read(ok(lee.send("GET", path(id, "/participations/me"), null)), "$.purchase")).isNull();
		assertThat((String) JsonPath.read(ok(lee.send("GET", "/api/recruitments/" + id, null)), "$.cancelReason"))
				.isEqualTo("카페 휴무");
	}

	private long createRecruitment() throws Exception {
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
		String body = "{\"title\":\"커피 사러 가요\",\"cafeId\":1,\"pickupPlace\":\"AI공학관\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":10}"
				.formatted(deadline, deadline.plusMinutes(30));
		HttpResponse<String> created = host.send("POST", "/api/recruitments", body);
		assertThat(created.statusCode()).isEqualTo(201);
		return longAt(created.body(), "$.recruitmentId");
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

	private static long longAt(String json, String path) {
		return ((Number) JsonPath.read(json, path)).longValue();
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
