package com.miri.backend.report;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.activity.dto.PickupStatsResponse;
import com.miri.backend.activity.service.PickupStatsService;
import com.miri.backend.contribution.PointScenario;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.service.RecruitmentService;
import com.miri.backend.report.dto.TradeReportRequest;
import com.miri.backend.report.service.TradeReportService;

/**
 * Task 10-3 일반 거래 신고(feedback-improvement-design §3.3, §4-07, §6, §8.5, §12). Fake 결제 공급자와 Testcontainers
 * MySQL을 쓰며 실제 토스 API를 부르지 않는다.
 *
 * <pre>
 * 구매 확정된 모집 recruitment(담당 host)
 *   lee·kim  결제, 3,000원 정산 몫(거래)
 *   park     결제, 요청 금액 0원(정산 몫 없음)
 *   choi     주문만, 미결제(구매 시작 때 제외)
 *   host     본인 주문
 * other 모집(담당 host): out 결제, 3,000원 정산 몫
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class TradeReportTests {

	private static final String REPORTS = "/api/recruitments/{id}/trade-reports";

	private static final Instant NOW = Instant.parse("2026-12-09T01:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private TradeReportService tradeReportService;

	@Autowired
	private PickupStatsService pickupStatsService;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PaymentService paymentService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private FakePaymentGateway gateway;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private PointScenario scenario;

	private long hostId;

	private long leeId;

	private long kimId;

	private long parkId;

	private long choiId;

	private long outId;

	private long recruitment;

	private long other;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		gateway.reset();
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		kimId = fixture.member("kim@example.com", "kim");
		parkId = fixture.member("park@example.com", "park");
		choiId = fixture.member("choi@example.com", "choi");
		outId = fixture.member("out@example.com", "out");
		OrderTestData.catalog(jdbcTemplate);
		scenario = new PointScenario(jdbcTemplate, CLOCK, recruitmentService, participationService, paymentService,
				purchaseService);

		recruitment = scenario.recruitment(hostId);
		other = scenario.recruitment(hostId);
		for (long member : List.of(leeId, kimId, parkId, choiId, hostId)) {
			scenario.order(member, recruitment);
		}
		for (long member : List.of(leeId, kimId, parkId)) {
			scenario.pay(member, recruitment);
		}
		scenario.order(outId, other);
		scenario.pay(outId, other);
		Map<Long, Integer> amounts = new HashMap<>();
		amounts.put(leeId, PointScenario.PRICE);
		amounts.put(kimId, PointScenario.PRICE);
		amounts.put(parkId, 0);
		scenario.confirmPurchase(hostId, recruitment, amounts);
		scenario.confirmPurchase(hostId, other, Map.of(outId, PointScenario.PRICE));
	}

	@AfterEach
	void cleanUp() {
		executor.shutdownNow();
		fixture.deleteAll();
	}

	// 참여자는 담당자를, 담당자는 고른 참여자를 신고한다. 방향마다 한 건이며 같은 방향의 재요청은 409이고 행이 늘지 않는다.
	// 피신고자는 요청에서 받지 않으므로 다른 회원 ID를 보내도 무시된다. 완료(COMPLETED) 모집에서도 접수한다.
	@Test
	void acceptsEachDirectionOnceBetweenTradeParties() throws Exception {
		long leeShare = settlementOf(leeId, recruitment);
		String reportedOther = "{\"reason\":\"ORDER_MISMATCH\",\"detail\":\"  확정 내역과 다른 메뉴를 받았어요.  \","
				+ "\"reporterId\":" + outId + ",\"reportedId\":" + outId + "}";
		mockMvc.perform(reportRequest(leeId, recruitment, reportedOther)).andExpectAll(status().isCreated(),
				header().string("X-Miri-Actor", Long.toString(leeId)), jsonPath("$.reportId").isNumber(),
				jsonPath("$.length()").value(1));
		long hostReport = report(hostId, recruitment, "NO_SHOW", "약속 장소에 오지 않았어요", participation(leeId));

		assertThat(rows()).containsExactly(
				List.of(leeShare, leeId, hostId, "ORDER_MISMATCH", "확정 내역과 다른 메뉴를 받았어요."),
				List.of(leeShare, hostId, leeId, "NO_SHOW", "약속 장소에 오지 않았어요"));
		// UTC로 저장한다.
		assertThat(jdbcTemplate.queryForObject("SELECT CAST(created_at AS CHAR) FROM trade_report WHERE id = ?",
				String.class, hostReport)).isEqualTo("2026-12-09 01:00:00.000000");

		assertCode(() -> report(leeId, recruitment, "OTHER", "다시 보냄", null), ErrorCode.TRADE_REPORT_ALREADY_EXISTS);
		mockMvc.perform(reportRequest(hostId, recruitment,
				"{\"reason\":\"OTHER\",\"detail\":\"다시 보냄\",\"participationId\":" + participation(leeId) + "}"))
				.andExpectAll(error(409, "TRADE_REPORT_ALREADY_EXISTS"));
		assertThat(count()).isEqualTo(2);

		CLOCK.set(NOW.plus(Duration.ofHours(12)));
		purchaseService.complete(hostId, recruitment);
		report(kimId, recruitment, "INAPPROPRIATE_CONDUCT", "불친절했어요", null);
		report(hostId, recruitment, "OTHER", "연락이 닿지 않았어요", participation(kimId));
		assertThat(count()).isEqualTo(4);
	}

	// 정산 몫이 없는 참여(0원·미결제), 비참여자, 다른 모집이나 담당자 본인의 참여, 없는 참여는 거래가 아니다(404).
	// 역할에 맞지 않는 대상 선택은 400이다. 어느 경우도 행이 생기지 않는다.
	@Test
	void rejectsNonPartiesAndTradesWithoutPositiveSettlement() {
		for (long member : List.of(parkId, choiId, outId)) {
			assertCode(() -> report(member, recruitment, "NO_SHOW", "설명", null), ErrorCode.TRADE_NOT_FOUND);
		}
		for (long participation : List.of(participation(parkId), participation(choiId), participation(hostId),
				participation(outId, other), 999_999L)) {
			assertCode(() -> report(hostId, recruitment, "NO_SHOW", "설명", participation), ErrorCode.TRADE_NOT_FOUND);
		}
		assertCode(() -> report(leeId, recruitment, "NO_SHOW", "설명", participation(leeId)), ErrorCode.INVALID_INPUT);
		assertCode(() -> report(leeId, recruitment, "NO_SHOW", "설명", participation(kimId)), ErrorCode.INVALID_INPUT);
		assertCode(() -> report(hostId, recruitment, "NO_SHOW", "설명", null), ErrorCode.INVALID_INPUT);
		assertThat(count()).isZero();
	}

	// 구매 확정 전(모집 중·구매 중)과 취소된 모집은 409, 없는 모집은 404다.
	@Test
	void acceptsOnlyPurchaseConfirmedOrCompletedRecruitments() {
		long open = scenario.recruitment(hostId);
		scenario.order(leeId, open);
		scenario.pay(leeId, open);
		assertCode(() -> report(leeId, open, "NO_SHOW", "설명", null), ErrorCode.TRADE_REPORT_NOT_ACTIONABLE);
		scenario.startPurchase(hostId, open);
		assertCode(() -> report(leeId, open, "NO_SHOW", "설명", null), ErrorCode.TRADE_REPORT_NOT_ACTIONABLE);
		assertCode(() -> report(hostId, open, "NO_SHOW", "설명", participation(leeId, open)),
				ErrorCode.TRADE_REPORT_NOT_ACTIONABLE);
		recruitmentService.cancel(hostId, open, new CancelRequest("사정이 생겼어요", true));
		assertCode(() -> report(leeId, open, "NO_SHOW", "설명", null), ErrorCode.TRADE_REPORT_NOT_ACTIONABLE);
		assertCode(() -> report(leeId, 999_999L, "NO_SHOW", "설명", null), ErrorCode.RECRUITMENT_NOT_FOUND);
		assertThat(count()).isZero();
	}

	// 사유는 네 가지뿐이고, 설명은 앞뒤 공백 제거 후 1~300자(코드 포인트)이며 줄바꿈·제어 문자를 쓸 수 없다. 요청 규칙 오류는
	// 모집 존재·상태보다 먼저 판정한다.
	@Test
	void validatesReasonAndDetail() {
		for (String reason : Arrays.asList("SPAM", "no_show", "", " NO_SHOW", null)) {
			assertCode(() -> report(leeId, recruitment, reason, "설명", null), ErrorCode.INVALID_INPUT);
		}
		for (String detail : Arrays.asList(null, "", "   ", "줄\n바꿈", "줄\r바꿈", "탭\t문자", "줄 구분",
				"문단 구분", "널\u0000문자", "가".repeat(301), " 끝에\n")) {
			assertCode(() -> report(leeId, recruitment, "OTHER", detail, null), ErrorCode.INVALID_INPUT);
		}
		assertCode(() -> report(leeId, 999_999L, "SPAM", "설명", null), ErrorCode.INVALID_INPUT);
		assertThat(count()).isZero();

		String emoji = "😀".repeat(300);
		report(leeId, recruitment, "OTHER", emoji, null);
		report(hostId, recruitment, "OTHER", "　 전각 공백도 제거 　", participation(leeId));
		assertThat(jdbcTemplate.queryForList("SELECT detail FROM trade_report ORDER BY id", String.class))
				.containsExactly(emoji, "전각 공백도 제거");
	}

	// 같은 방향의 동시 요청은 한 건만 접수되고 나머지는 409다. 반대 방향은 각각 접수된다.
	@Test
	void serializesConcurrentReportsPerDirection() throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<?>> results = new ArrayList<>();
		for (int i = 0; i < 2; i++) {
			results.add(executor.submit(() -> {
				start.await();
				return report(leeId, recruitment, "NO_SHOW", "설명", null);
			}));
			results.add(executor.submit(() -> {
				start.await();
				return report(hostId, recruitment, "NO_SHOW", "설명", participation(leeId));
			}));
		}
		start.countDown();
		int created = 0;
		int duplicated = 0;
		for (Future<?> result : results) {
			try {
				result.get(30, TimeUnit.SECONDS);
				created++;
			}
			catch (java.util.concurrent.ExecutionException failure) {
				assertThat(failure.getCause()).isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.TRADE_REPORT_ALREADY_EXISTS));
				duplicated++;
			}
		}
		assertThat(created).isEqualTo(2);
		assertThat(duplicated).isEqualTo(2);
		assertThat(jdbcTemplate.queryForList("SELECT reporter_id FROM trade_report ORDER BY reporter_id", Long.class))
				.containsExactlyInAnyOrder(leeId, hostId);
	}

	// 신고는 정산·결제·환불·포인트·픽업 실적을 바꾸지 않는다. 신고 뒤에도 미수령 신고(A8)와 수령 확인(A7)은 기존 규칙대로다.
	@Test
	void leavesSettlementPaymentPointsAndStatsUntouched() {
		List<Map<String, Object>> before = otherDomainRows();
		PickupStatsResponse hostStats = pickupStatsService.getMine(hostId);

		report(leeId, recruitment, "NO_SHOW", "오지 않았어요", null);
		report(hostId, recruitment, "NO_SHOW", "오지 않았어요", participation(leeId));
		report(kimId, recruitment, "ORDER_MISMATCH", "메뉴가 달라요", null);

		assertThat(otherDomainRows()).isEqualTo(before);
		assertThat(pickupStatsService.getMine(hostId)).isEqualTo(hostStats);
		assertThat(paymentService.reportPickupIssue(leeId, recruitment, "못 받았어요").settlement().status())
				.isEqualTo(SettlementStatus.ON_HOLD);
		assertThat(paymentService.confirmPickup(kimId, recruitment).settlement().status())
				.isEqualTo(SettlementStatus.RELEASED);
	}

	// 형식 오류는 400, CSRF·인증·요청 계정 헤더는 기존 계약을 따른다.
	@Test
	void followsJsonSecurityAndActorContracts() throws Exception {
		for (String body : List.of("{\"reason\":1,\"detail\":\"설명\"}", "{\"reason\":\"NO_SHOW\",\"detail\":true}",
				"{\"reason\":\"NO_SHOW\"}", "{\"detail\":\"설명\"}",
				"{\"reason\":\"NO_SHOW\",\"detail\":\"설명\",\"participationId\":\"" + participation(leeId) + "\"}",
				"{\"reason\":\"NO_SHOW\",\"detail\":\"설명\",\"participationId\":1.5}", "[]", "")) {
			mockMvc.perform(reportRequest(hostId, recruitment, body)).andExpectAll(error(400, "INVALID_INPUT"));
		}
		String valid = "{\"reason\":\"NO_SHOW\",\"detail\":\"설명\"}";
		mockMvc.perform(post(REPORTS, recruitment).with(asActor(leeId)).contentType(MediaType.APPLICATION_JSON)
				.content(valid)).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));
		mockMvc.perform(post(REPORTS, recruitment).with(csrf()).with(expectActor("guest"))
				.contentType(MediaType.APPLICATION_JSON).content(valid)).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(post(REPORTS, recruitment).with(authenticatedMember(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(valid))
				.andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		mockMvc.perform(post(REPORTS, recruitment).with(authenticatedMember(leeId)).with(csrf())
				.with(expectActor(Long.toString(kimId))).contentType(MediaType.APPLICATION_JSON).content(valid))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		assertThat(count()).isZero();
	}

	private long report(long memberId, long recruitmentId, @Nullable String reason, @Nullable String detail,
			@Nullable Long participationId) {
		return tradeReportService
				.report(memberId, recruitmentId, new TradeReportRequest(reason, detail, participationId))
				.reportId();
	}

	private MockHttpServletRequestBuilder reportRequest(long memberId, long recruitmentId, String body) {
		return post(REPORTS, recruitmentId).with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private long participation(long memberId) {
		return participation(memberId, recruitment);
	}

	private long participation(long memberId, long recruitmentId) {
		return scenario.participationId(memberId, recruitmentId);
	}

	private long settlementOf(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForObject("""
				SELECT s.id FROM settlement s JOIN payment p ON p.id = s.payment_id
				WHERE p.recruitment_id = ? AND p.member_id = ?""", Long.class, recruitmentId, memberId);
	}

	private int count() {
		return scenario.count("trade_report");
	}

	private List<List<Object>> rows() {
		return jdbcTemplate.query(
				"SELECT settlement_id, reporter_id, reported_id, reason_code, detail FROM trade_report ORDER BY id",
				(rs, i) -> List.of(rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getString(4), rs.getString(5)));
	}

	/** 신고 외 도메인의 행 전체: 정산·결제·환불·포인트·모집. */
	private List<Map<String, Object>> otherDomainRows() {
		List<Map<String, Object>> rows = new ArrayList<>(scenario.pointRows());
		for (String table : List.of("settlement", "recruitment", "participation")) {
			rows.addAll(jdbcTemplate.queryForList("SELECT * FROM " + table + " ORDER BY id"));
		}
		// 결제·환불에는 BINARY 컬럼(byte[]는 참조 비교)이 있어 상태와 금액 컬럼만 비교한다.
		rows.addAll(jdbcTemplate.queryForList("""
				SELECT id, status, amount, refund_reserved_amount, refunded_amount, updated_at FROM payment ORDER BY id"""));
		rows.addAll(jdbcTemplate.queryForList(
				"SELECT id, status, amount, attempts, canceled_at, updated_at FROM payment_cancel ORDER BY id"));
		return rows;
	}

	private static void assertCode(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOfSatisfying(BusinessException.class,
				e -> assertThat(e.getErrorCode()).isEqualTo(code));
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] { status().is(status), jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
