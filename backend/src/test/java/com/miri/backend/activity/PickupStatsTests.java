package com.miri.backend.activity;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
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
import com.miri.backend.payment.domain.SettlementHoldReason;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * Task 10-2 픽업 실적(feedback-improvement-design §3.2, §6, §12). 정산 몫의 최초 수령 시각만 센다. Fake 결제 공급자와
 * Testcontainers MySQL을 쓰며 실제 토스 API를 부르지 않는다.
 *
 * <pre>
 * host 담당자, lee·park·kim·choi 참여자. 기본 주문은 크로플 1(3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PickupStatsTests {

	private static final String MINE = "/api/members/me/pickup-stats";

	private static final String HOST = "/api/recruitments/{id}/pickup-stats/host";

	private static final Instant NOW = Instant.parse("2026-12-09T01:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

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

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private PointScenario scenario;

	private long hostId;

	private long leeId;

	private long parkId;

	private long kimId;

	private long choiId;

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
		parkId = fixture.member("park@example.com", "park");
		kimId = fixture.member("kim@example.com", "kim");
		choiId = fixture.member("choi@example.com", "choi");
		OrderTestData.catalog(jdbcTemplate);
		scenario = new PointScenario(jdbcTemplate, CLOCK, recruitmentService, participationService, paymentService,
				purchaseService);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 양수 정산 몫의 최초 수령 확인만 센다. 미결제 제외·전량 미구매·0원은 정산 몫이 없어 수령을 확인할 수도, 셀 수도 없다.
	// 중복 확인은 409로 끝나고 건수를 늘리지 않는다.
	@Test
	void countsOnlyFirstReceiptOfPositiveSettlements() {
		long recruitment = scenario.recruitment(hostId);
		for (long member : List.of(leeId, parkId, kimId, choiId)) {
			scenario.order(member, recruitment);
		}
		for (long member : List.of(leeId, parkId, kimId)) {
			scenario.pay(member, recruitment);
		}
		Map<Long, Integer> amounts = new HashMap<>();
		amounts.put(leeId, PointScenario.PRICE);
		amounts.put(parkId, null);
		amounts.put(kimId, 0);
		scenario.confirmPurchase(hostId, recruitment, amounts);
		assertStats(hostId, 0, 0);

		paymentService.confirmPickup(leeId, recruitment);
		assertThatThrownBy(() -> paymentService.confirmPickup(leeId, recruitment))
				.isInstanceOfSatisfying(BusinessException.class,
						e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.PICKUP_ALREADY_CONFIRMED));
		for (long member : List.of(parkId, kimId, choiId)) {
			assertThatThrownBy(() -> paymentService.confirmPickup(member, recruitment))
					.isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.SETTLEMENT_NOT_FOUND));
		}

		assertStats(hostId, 1, 0);
		assertStats(leeId, 0, 1);
		for (long member : List.of(parkId, kimId, choiId)) {
			assertStats(member, 0, 0);
		}
	}

	// 한 모집의 서로 다른 수령자는 합산하고, 같은 상대와의 다른 거래도 따로 센다. 역할별 건수는 서로 독립이다.
	@Test
	void sumsReceiversAcrossRecruitmentsByRole() {
		long first = scenario.recruitment(hostId);
		long second = scenario.recruitment(hostId);
		long reversed = scenario.recruitment(leeId);
		for (long member : List.of(leeId, parkId)) {
			scenario.order(member, first);
			scenario.pay(member, first);
		}
		scenario.order(leeId, second);
		scenario.pay(leeId, second);
		scenario.order(hostId, reversed);
		scenario.pay(hostId, reversed);
		scenario.confirmPurchase(hostId, first, Map.of(leeId, PointScenario.PRICE, parkId, PointScenario.PRICE));
		scenario.confirmPurchase(hostId, second, Map.of(leeId, PointScenario.PRICE));
		scenario.confirmPurchase(leeId, reversed, Map.of(hostId, PointScenario.PRICE));

		paymentService.confirmPickup(leeId, first);
		paymentService.confirmPickup(parkId, first);
		paymentService.confirmPickup(leeId, second);
		paymentService.confirmPickup(hostId, reversed);

		assertStats(hostId, 3, 1);
		assertStats(leeId, 1, 2);
		assertStats(parkId, 0, 1);
		assertThat(pickupStatsService.getHost(first)).isEqualTo(new PickupStatsResponse(3, 1));
		assertThat(pickupStatsService.getHost(reversed)).isEqualTo(new PickupStatsResponse(1, 2));
	}

	// 미수령 신고, 담당자의 모집 완료, 결제가 없는 모집의 완료만으로는 세지 않는다. 신고 뒤의 A7과 포인트 예약이 만료된 뒤의 늦은
	// A7은 정상으로 센다.
	@Test
	void ignoresIssueReportsAndCompletionButCountsLateReceipts() {
		long recruitment = scenario.recruitment(hostId);
		long free = scenario.freeRecruitment(hostId);
		for (long member : List.of(leeId, parkId)) {
			scenario.order(member, recruitment);
			scenario.pay(member, recruitment);
		}
		scenario.order(kimId, free);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, PointScenario.PRICE, parkId, PointScenario.PRICE));
		scenario.confirmPurchase(hostId, free, Map.of(kimId, PointScenario.PRICE));

		paymentService.reportPickupIssue(leeId, recruitment, "못 받았어요");
		CLOCK.set(NOW.plus(Duration.ofHours(12)));
		purchaseService.complete(hostId, recruitment);
		purchaseService.complete(hostId, free);
		assertStats(hostId, 0, 0);
		assertStats(kimId, 0, 0);

		paymentService.confirmPickup(leeId, recruitment);
		assertStats(hostId, 1, 0);

		CLOCK.set(NOW.plus(Duration.ofDays(8)));
		paymentService.confirmPickup(parkId, recruitment);
		assertStats(hostId, 2, 0);
		assertStats(parkId, 0, 1);
		assertThat(scenario.resolutions(parkId, recruitment)).containsExactly("RETURN:EXPIRED");
	}

	// 환불 실패 보류와 모의 정산 완료가 섞여도, 모집이 완료되지 않아도 수령 확인 건수는 같다.
	@Test
	void countsIndependentlyOfRefundAndSettlementState() {
		long recruitment = scenario.recruitment(hostId);
		for (long member : List.of(leeId, parkId)) {
			scenario.order(member, recruitment);
		}
		gateway.partialCancelable(PointScenario.paymentKey(leeId, recruitment), false);
		scenario.pay(leeId, recruitment);
		scenario.pay(parkId, recruitment);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 2000, parkId, 2000));

		assertThat(paymentService.confirmPickup(leeId, recruitment).settlement().holdReason())
				.isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
		assertThat(paymentService.confirmPickup(parkId, recruitment).settlement().status())
				.isEqualTo(SettlementStatus.RELEASED);

		assertThat(jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class,
				recruitment)).isEqualTo("PURCHASE_CONFIRMED");
		assertStats(hostId, 2, 0);
		assertStats(leeId, 0, 1);
		assertStats(parkId, 0, 1);
	}

	// 본인 실적은 본인 것만, 담당자 요약은 모집을 볼 수 있는 로그인 회원 누구나. 응답은 두 건수뿐이고 요청 계정 헤더 계약을 따른다.
	@Test
	void exposesCountsOnlyThroughAuthenticatedActorBoundApis() throws Exception {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		scenario.pay(leeId, recruitment);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, PointScenario.PRICE));
		paymentService.confirmPickup(leeId, recruitment);

		mockMvc.perform(get(MINE).with(asActor(leeId))).andExpectAll(status().isOk(),
				header().string("X-Miri-Actor", Long.toString(leeId)), header().string("Cache-Control", "no-store"),
				jsonPath("$.providedPickupCount").value(0), jsonPath("$.receivedPickupCount").value(1),
				jsonPath("$.length()").value(2));
		mockMvc.perform(get(MINE).with(asActor(kimId))).andExpectAll(status().isOk(),
				jsonPath("$.providedPickupCount").value(0), jsonPath("$.receivedPickupCount").value(0));
		// 참여하지 않은 회원도 담당자 요약을 본다. 담당자 ID·닉네임·이메일은 응답에 없다.
		mockMvc.perform(get(HOST, recruitment).with(asActor(kimId))).andExpectAll(status().isOk(),
				header().string("X-Miri-Actor", Long.toString(kimId)),
				jsonPath("$.providedPickupCount").value(1), jsonPath("$.receivedPickupCount").value(0),
				jsonPath("$.length()").value(2));

		mockMvc.perform(get(HOST, 999_999L).with(asActor(kimId))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		for (String path : List.of(MINE, HOST.replace("{id}", Long.toString(recruitment)))) {
			mockMvc.perform(get(path)).andExpectAll(error(401, "UNAUTHENTICATED"));
			mockMvc.perform(get(path).with(expectActor("guest"))).andExpectAll(error(401, "UNAUTHENTICATED"));
			mockMvc.perform(get(path).with(authenticatedMember(leeId)))
					.andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
			mockMvc.perform(get(path).with(authenticatedMember(leeId)).with(expectActor(Long.toString(hostId))))
					.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		}
	}

	private void assertStats(long memberId, long provided, long received) {
		assertThat(pickupStatsService.getMine(memberId)).as("member %d", memberId)
				.isEqualTo(new PickupStatsResponse(provided, received));
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] { status().is(status), jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
