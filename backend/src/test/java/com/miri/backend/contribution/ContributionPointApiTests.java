package com.miri.backend.contribution;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.service.RecruitmentService;

/** 내 기여 포인트 API와 주문 API의 포인트 부족 응답(설계 §6). 세션 인증·요청 계정 확인·오류 형식은 기존 계약을 따른다. */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class ContributionPointApiTests {

	private static final String POINTS = "/api/members/me/contribution-points";

	private static final Instant NOW = Instant.parse("2026-12-09T01:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PaymentService paymentService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private PointScenario scenario;

	private long hostId;

	private long leeId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		scenario = new PointScenario(jdbcTemplate, CLOCK, recruitmentService, participationService, paymentService,
				purchaseService);
	}

	@AfterEach
	void cleanUp() {
		try {
			scenario.assertLedgerInvariants();
		}
		finally {
			fixture.deleteAll();
		}
	}

	// 포인트 기록이 없으면 최초 지급 5P를 보여 준다. 응답은 두 필드뿐이고 기존 요청 계정 헤더 계약을 따른다.
	@Test
	void returnsWelcomePointsBeforeAnyWrite() throws Exception {
		mockMvc.perform(get(POINTS).with(asActor(leeId))).andExpectAll(status().isOk(),
				header().string("X-Miri-Actor", Long.toString(leeId)), header().string("Cache-Control", "no-store"),
				jsonPath("$.availablePoints").value(5), jsonPath("$.reservedPoints").value(0),
				jsonPath("$.length()").value(2));
		assertThat(scenario.count("point_account")).isZero();
	}

	// 본인 값만 보이고, 만료된 예약은 DB를 바꾸지 않고 사용 가능 포인트로 계산한다.
	@Test
	void returnsOwnBalanceIncludingExpiredReservationsWithoutWriting() throws Exception {
		long first = scenario.recruitment(hostId);
		scenario.order(leeId, first);
		CLOCK.set(NOW.plus(Duration.ofDays(3)));
		scenario.order(leeId, scenario.recruitment(hostId));

		mockMvc.perform(get(POINTS).with(asActor(leeId))).andExpectAll(status().isOk(),
				jsonPath("$.availablePoints").value(3), jsonPath("$.reservedPoints").value(2));
		mockMvc.perform(get(POINTS).with(asActor(hostId))).andExpectAll(status().isOk(),
				jsonPath("$.availablePoints").value(5), jsonPath("$.reservedPoints").value(0));

		CLOCK.set(NOW.plus(Duration.ofDays(7)));
		List<Map<String, Object>> before = scenario.pointRows();
		mockMvc.perform(get(POINTS).with(asActor(leeId))).andExpectAll(status().isOk(),
				jsonPath("$.availablePoints").value(4), jsonPath("$.reservedPoints").value(1));
		assertThat(scenario.pointRows()).isEqualTo(before);
	}

	@Test
	void requiresLoginAndExpectedActor() throws Exception {
		mockMvc.perform(get(POINTS)).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get(POINTS).with(authenticatedMember(leeId))).andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		mockMvc.perform(get(POINTS).with(authenticatedMember(leeId)).with(expectActor(Long.toString(hostId))))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		mockMvc.perform(get(POINTS).with(authenticatedMember(leeId)).with(expectActor("guest")))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		// 조회 전용이다. 쓰기 메서드는 매핑이 없다.
		mockMvc.perform(post(POINTS).with(asActor(leeId)).with(csrf())).andExpect(status().is4xxClientError());
		assertThat(scenario.count("point_account")).isZero();
	}

	// 결제 필수 모집의 신규 참여에서 잔액이 없으면 409 INSUFFICIENT_CONTRIBUTION_POINTS이고 주문이 저장되지 않는다.
	@Test
	void rejectsNewPaidParticipationWithoutPoints() throws Exception {
		for (int i = 0; i < 5; i++) {
			scenario.order(leeId, scenario.recruitment(hostId));
		}
		long recruitment = scenario.recruitment(hostId);

		mockMvc.perform(put("/api/recruitments/{id}/participations/me", recruitment).with(asActor(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"items\":[{\"menuId\":101,\"optionIds\":[],\"quantity\":1}]}"))
				.andExpectAll(error(409, "INSUFFICIENT_CONTRIBUTION_POINTS"));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation WHERE recruitment_id = ?",
				Integer.class, recruitment)).isZero();
		mockMvc.perform(get(POINTS).with(asActor(leeId))).andExpectAll(status().isOk(),
				jsonPath("$.availablePoints").value(0), jsonPath("$.reservedPoints").value(5));
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] { status().is(status), jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
