package com.miri.backend.global.security;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.member.service.SignupService;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 인증·CSRF·계정 검사(ActorBinding)를 통과한 요청이 처리되는 동안 같은 세션이 로그아웃해도
 * 그 요청은 원래 회원으로 끝나고, 로그아웃 뒤의 요청은 인증되지 않는다(회원 정책 11장).
 *
 * <p>같은 세션의 요청들은 세션에 저장된 SecurityContext 객체 하나를 함께 쓴다. 로그아웃이 그 객체의 인증을
 * 지우면(clearAuthentication 기본값) 계정 검사 뒤 컨트롤러에서 인증 주체가 사라져 상세는 GUEST로, 쓰기는 500으로 끝났다.
 *
 * <p>대기 시간 대신 래치로 순서를 고정한다. 요청은 ActorBinding 뒤 관찰 지점에서 멈추고, 테스트가 로그아웃을
 * 끝낸 뒤에야 재개된다. 래치의 제한 시간은 순서 제어가 아니라 테스트가 멈춰 있지 않게 하는 안전장치다.
 */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT)
@Import({ TestcontainersConfiguration.class, LogoutDuringRequestIntegrationTests.PausePoint.class })
class LogoutDuringRequestIntegrationTests {

	private static final String PAUSE_HEADER = "X-Test-Pause";

	private static final String PASSWORD = "correct-password";

	private static final long GATE_TIMEOUT_SECONDS = 10;

	@LocalServerPort
	private int port;

	@Autowired
	private SignupService signupService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private RequestGate gate;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long parkId;

	private long recruitmentId;

	@BeforeEach
	void setUp() throws Exception {
		fixture = new RecruitmentFixture(jdbcTemplate);
		OrderTestData.catalog(jdbcTemplate);
		kimId = signupService.signup("kim@example.com", PASSWORD, "kim").getId();
		leeId = signupService.signup("lee@example.com", PASSWORD, "lee").getId();
		parkId = signupService.signup("park@example.com", PASSWORD, "park").getId();

		Browser host = login("kim@example.com");
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
		HttpResponse<String> created = host.send("POST", "/api/recruitments",
				"{\"title\":\"커피 사러 가요\",\"cafeId\":1,\"pickupPlace\":\"AI공학관\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":10}"
						.formatted(deadline, deadline.plusMinutes(30)));
		assertThat(created.statusCode()).isEqualTo(201);
		recruitmentId = JsonPath.<Number>read(created.body(), "$.recruitmentId").longValue();
		assertThat(login("lee@example.com").send("PUT", myOrder(), order(item(101, 1))).statusCode()).isEqualTo(200);
		assertThat(login("park@example.com").send("PUT", myOrder(), order(item(101, 3))).statusCode()).isEqualTo(200);
		gate.reset();
	}

	@AfterEach
	void cleanUp() {
		gate.releaseAll();
		fixture.deleteAll();
	}

	@Test
	void inFlightDetailKeepsHostPrincipalWhenSameSessionLogsOut() throws Exception {
		Browser host = login("kim@example.com");
		String sessionCookie = host.cookie;

		HttpResponse<String> resumed = pausedDuringLogout(host, "GET", detail(), null);

		assertThat(gate.actorHeaderAtPause).isEqualTo(Long.toString(kimId));
		assertThat(gate.principalAtPause).isEqualTo(Long.toString(kimId));
		assertThat(gate.principalAfterLogout).isEqualTo(Long.toString(kimId));
		assertThat(resumed.statusCode()).isEqualTo(200);
		assertThat(resumed.headers().firstValue(ActorBinding.ACTUAL_ACTOR)).hasValue(Long.toString(kimId));
		assertThat(JsonPath.<String>read(resumed.body(), "$.viewerRole")).isEqualTo("HOST");
		assertSessionStaysLoggedOut(host, sessionCookie);
	}

	@Test
	void inFlightOrderReplaceCompletesAsOriginalMemberWhenSameSessionLogsOut() throws Exception {
		Browser participant = login("lee@example.com");
		String sessionCookie = participant.cookie;

		HttpResponse<String> resumed = pausedDuringLogout(participant, "PUT", myOrder(), order(item(100, 2, 5000)));

		assertThat(gate.principalAtPause).isEqualTo(Long.toString(leeId));
		assertThat(gate.principalAfterLogout).isEqualTo(Long.toString(leeId));
		assertThat(resumed.statusCode()).isEqualTo(200);
		assertThat(resumed.headers().firstValue(ActorBinding.ACTUAL_ACTOR)).hasValue(Long.toString(leeId));
		assertThat(JsonPath.<Integer>read(resumed.body(), "$.totalQuantity")).isEqualTo(2);
		// 원래 회원의 주문만 교체되고 다른 회원의 주문과 참여는 바뀌지 않는다.
		assertThat(orderedMenus(leeId)).isEqualTo("100x2");
		assertThat(orderedMenus(parkId)).isEqualTo("101x3");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation WHERE member_id = ?", Long.class,
				kimId)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation", Long.class)).isEqualTo(2);
		assertSessionStaysLoggedOut(participant, sessionCookie);
	}

	/**
	 * 요청을 ActorBinding 뒤에서 멈추고, 같은 세션 쿠키로 로그아웃한 뒤 재개한다. 로그아웃 직후 기존 세션이
	 * 보호 자원에 접근하지 못하는 것도 이 순서 안에서 확인한다.
	 */
	private HttpResponse<String> pausedDuringLogout(Browser browser, String method, String path, String body)
			throws Exception {
		CompletableFuture<HttpResponse<String>> paused = CompletableFuture.supplyAsync(() -> {
			try {
				return browser.send(method, path, body, PAUSE_HEADER);
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
		assertThat(gate.entered.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)).as("request reached pause point").isTrue();

		Browser otherTab = browser.sameSession();
		otherTab.refreshCsrf();
		HttpResponse<String> logout = otherTab.post("/api/auth/logout", "");
		assertThat(logout.statusCode()).isEqualTo(204);
		assertThat(browser.sameSession().get("/api/members/me").statusCode()).as("right after logout").isEqualTo(401);

		gate.release.countDown();
		return paused.get(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS);
	}

	/** 처리 중이던 요청이 끝난 뒤에도 기존 세션 쿠키와, 그 응답이 준 쿠키(있다면) 모두 인증되지 않는다. */
	private void assertSessionStaysLoggedOut(Browser browser, String sessionCookie) throws Exception {
		Browser original = browser.sameSession();
		original.cookie = sessionCookie;
		assertThat(original.get("/api/members/me").statusCode()).isEqualTo(401);
		assertThat(original.send("GET", myOrder(), null).statusCode()).isEqualTo(401);
		assertThat(browser.get("/api/members/me").statusCode()).isEqualTo(401);
	}

	private String orderedMenus(long memberId) {
		return String.join(",", jdbcTemplate.queryForList("""
				SELECT CONCAT(oi.menu_id, 'x', oi.quantity) FROM order_item oi
				JOIN participation p ON p.id = oi.participation_id
				WHERE p.member_id = ? AND p.recruitment_id = ? ORDER BY oi.id""", String.class, memberId, recruitmentId));
	}

	private String detail() {
		return "/api/recruitments/" + recruitmentId;
	}

	private String myOrder() {
		return detail() + "/participations/me";
	}

	private Browser login(String email) throws Exception {
		Browser browser = new Browser();
		browser.refreshCsrf();
		HttpResponse<String> login = browser.post("/api/auth/login",
				"email=" + URLEncoder.encode(email, StandardCharsets.UTF_8) + "&password=" + PASSWORD);
		assertThat(login.statusCode()).isEqualTo(200);
		browser.memberId = JsonPath.<Number>read(login.body(), "$.memberId").longValue();
		// 로그인하면 세션과 CSRF 토큰이 바뀐다.
		browser.refreshCsrf();
		return browser;
	}

	private static String currentActor() {
		var authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication != null && authentication.getPrincipal() instanceof MemberPrincipal principal
				? Long.toString(principal.memberId()) : ActorBinding.GUEST;
	}

	/** 관찰 지점에서 멈춘 요청과 테스트 스레드가 순서를 맞추는 래치 */
	static final class RequestGate {

		volatile CountDownLatch entered;

		volatile CountDownLatch release;

		volatile String actorHeaderAtPause;

		volatile String principalAtPause;

		volatile String principalAfterLogout;

		void reset() {
			entered = new CountDownLatch(1);
			release = new CountDownLatch(1);
			actorHeaderAtPause = null;
			principalAtPause = null;
			principalAfterLogout = null;
		}

		void releaseAll() {
			if (release != null) {
				release.countDown();
			}
		}

		void pause(HttpServletResponse response) throws InterruptedException {
			actorHeaderAtPause = response.getHeader(ActorBinding.ACTUAL_ACTOR);
			principalAtPause = currentActor();
			entered.countDown();
			if (!release.await(GATE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Paused request was not released");
			}
			// 컨트롤러가 인수로 받기 직전의 인증 주체
			principalAfterLogout = currentActor();
		}

	}

	/** ActorBinding보다 뒤, 컨트롤러 직전에 요청을 멈추는 관찰 지점 */
	@TestConfiguration(proxyBeanMethods = false)
	static class PausePoint {

		@Bean
		RequestGate requestGate() {
			return new RequestGate();
		}

		@Bean
		WebMvcConfigurer pausePoint(RequestGate gate) {
			return new WebMvcConfigurer() {
				@Override
				public void addInterceptors(InterceptorRegistry registry) {
					registry.addInterceptor(new HandlerInterceptor() {
						@Override
						public boolean preHandle(HttpServletRequest request, HttpServletResponse response,
								Object handler) throws Exception {
							if (request.getHeader(PAUSE_HEADER) != null) {
								if (response.getHeader(ActorBinding.ACTUAL_ACTOR) == null) {
									throw new IllegalStateException("Pause point must run after ActorBinding");
								}
								gate.pause(response);
							}
							return true;
						}
					}).addPathPatterns("/api/**").order(Ordered.LOWEST_PRECEDENCE);
				}
			};
		}

	}

	private final class Browser {

		private final HttpClient client = HttpClient.newHttpClient();

		private String cookie;

		private long memberId;

		private String csrfHeader;

		private String csrfToken;

		/** 같은 쿠키를 쓰는 다른 탭 */
		Browser sameSession() {
			Browser copy = new Browser();
			copy.cookie = cookie;
			copy.memberId = memberId;
			copy.csrfHeader = csrfHeader;
			copy.csrfToken = csrfToken;
			return copy;
		}

		void refreshCsrf() throws Exception {
			HttpResponse<String> csrf = get("/api/auth/csrf");
			csrfHeader = JsonPath.read(csrf.body(), "$.headerName");
			csrfToken = JsonPath.read(csrf.body(), "$.token");
		}

		HttpResponse<String> get(String path) throws Exception {
			return exchange(request(path).GET());
		}

		HttpResponse<String> post(String path, String form) throws Exception {
			return exchange(request(path).header("Content-Type", "application/x-www-form-urlencoded")
					.header(csrfHeader, csrfToken).POST(BodyPublishers.ofString(form)));
		}

		HttpResponse<String> send(String method, String path, String body) throws Exception {
			return send(method, path, body, null);
		}

		HttpResponse<String> send(String method, String path, String body, String pause) throws Exception {
			HttpRequest.Builder builder = request(path).header(ActorBinding.EXPECTED_ACTOR, Long.toString(memberId));
			if (pause != null) {
				builder.header(pause, "1");
			}
			if (!method.equals("GET")) {
				builder.header(csrfHeader, csrfToken);
			}
			if (body == null) {
				builder.method(method, BodyPublishers.noBody());
			}
			else {
				builder.header("Content-Type", "application/json").method(method, BodyPublishers.ofString(body));
			}
			return exchange(builder);
		}

		private HttpRequest.Builder request(String path) {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
			if (cookie != null) {
				builder.header("Cookie", cookie);
			}
			return builder;
		}

		private HttpResponse<String> exchange(HttpRequest.Builder builder) throws Exception {
			HttpResponse<String> response = client.send(builder.build(), BodyHandlers.ofString());
			response.headers().firstValue("Set-Cookie").ifPresent(value -> cookie = value.split(";")[0]);
			return response;
		}

	}

}
