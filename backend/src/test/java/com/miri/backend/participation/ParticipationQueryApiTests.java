package com.miri.backend.participation;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

import jakarta.persistence.EntityManagerFactory;

// Hibernate 통계는 같은 SessionFactory를 쓰는 영수증 스케줄러의 SQL도 집계한다.
@SpringBootTest(properties = { "spring.jpa.properties.hibernate.generate_statistics=true",
		"miri.receipt.cleanup-enabled=false" })
@Import(TestcontainersConfiguration.class)
class ParticipationQueryApiTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private MockMvc mockMvc;

	private Statistics statistics;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long parkId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		leeId = fixture.member("lee@example.com", "lee");
		parkId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService
				.create(kimId, new RecruitmentRequest("제목", 1L, "장소", DEADLINE, DEADLINE.plusMinutes(30), 30))
				.recruitmentId();
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void comparesExpectedActorBeforeReturningOrChangingAnOrder() throws Exception {
		String path = myOrderPath(recruitmentId);
		putOrder(leeId, order(item(101, 2)));
		mockMvc.perform(get(path).with(authenticatedMember(leeId)).header("X-Miri-Expected-Actor", kimId))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"))
				.andExpect(jsonPath("$.items").doesNotExist());
		mockMvc.perform(put(path).with(authenticatedMember(leeId)).with(csrf()).header("X-Miri-Expected-Actor", kimId)
				.contentType(MediaType.APPLICATION_JSON).content(order(item(101, 3))))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		mockMvc.perform(delete(path).with(authenticatedMember(leeId)).with(csrf()).header("X-Miri-Expected-Actor", kimId))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		getMyOrder(leeId).andExpectAll(status().isOk(), jsonPath("$.totalQuantity").value(2),
				header().string("X-Miri-Actor", Long.toString(leeId)), header().string("Cache-Control", "no-store"));
		mockMvc.perform(delete(path).with(as(leeId)).with(csrf()))
				.andExpectAll(status().isNoContent(), header().string("X-Miri-Actor", Long.toString(leeId)),
							content().string(""));
	}

	@Test
	void rejectsMissingMalformedAndDuplicateActorsAndAllowsGuestDetail() throws Exception {
		String path = "/api/recruitments/" + recruitmentId;
		mockMvc.perform(get(path)).andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		mockMvc.perform(get(myOrderPath(recruitmentId)).with(authenticatedMember(leeId)))
				.andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		for (String invalid : List.of("", "0", "01", "+1", "GUEST", "9223372036854775808", "guest,guest")) {
			mockMvc.perform(get(path).header("X-Miri-Expected-Actor", invalid))
					.andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		}
		mockMvc.perform(get(path).header("X-Miri-Expected-Actor", "guest", "guest"))
				.andExpectAll(error(400, "INVALID_EXPECTED_ACTOR"));
		mockMvc.perform(get(path).header("X-Miri-Expected-Actor", "guest"))
				.andExpectAll(status().isOk(), jsonPath("$.viewerRole").value("GUEST"),
								header().string("X-Miri-Actor", "guest"));
		mockMvc.perform(get(path).with(authenticatedMember(leeId)).header("X-Miri-Expected-Actor", "guest"))
				.andExpectAll(error(409, "ACCOUNT_CHANGED"));
		mockMvc.perform(get(myOrderPath(recruitmentId)).header("X-Miri-Expected-Actor", leeId))
				.andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get(hostOrdersPath(recruitmentId)).with(as(leeId)))
				.andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(delete(myOrderPath(recruitmentId)).with(authenticatedMember(leeId)).header("X-Miri-Expected-Actor", kimId))
				.andExpectAll(error(403, "INVALID_CSRF_TOKEN"));
	}

	// 응답은 현재 카탈로그가 아니라 주문 시점 스냅샷이다.
	@Test
	void showsMyOrderFromSnapshot() throws Exception {
		putOrder(leeId, order(item(100, 2, 5010, 5000), item(101, 1)));
		changeCatalog();

		getMyOrder(leeId).andExpectAll(
				status().isOk(),
				jsonPath("$.recruitmentId").value(recruitmentId),
				jsonPath("$.items.length()").value(2),
				jsonPath("$.items[0].menuName").value("아메리카노"),
				jsonPath("$.items[0].basePrice").value(1500),
				jsonPath("$.items[0].options[*].optionId").value(contains(5000, 5010)),
				jsonPath("$.items[0].options[1].optionName").value("1샷"),
				jsonPath("$.items[0].options[1].extraPrice").value(500),
				jsonPath("$.items[0].unitPrice").value(2000),
				jsonPath("$.items[0].lineAmount").value(4000),
				jsonPath("$.items[1].menuName").value("크로플"),
				jsonPath("$.totalQuantity").value(3),
				jsonPath("$.expectedAmount").value(7000),
				content().string(not(containsString("example.com"))));
	}

	// P8: 참여하지 않은 회원은 404다. 담당자도 본인 주문이 없으면 404다.
	@Test
	void requiresParticipationForMyOrder() throws Exception {
		putOrder(leeId, order(item(101, 1)));

		getMyOrder(parkId).andExpectAll(error(404, "PARTICIPATION_NOT_FOUND"));
		getMyOrder(kimId).andExpectAll(error(404, "PARTICIPATION_NOT_FOUND"));
		mockMvc.perform(get(myOrderPath(recruitmentId))).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get(myOrderPath(999999)).with(as(leeId))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));

		mockMvc.perform(delete(myOrderPath(recruitmentId)).with(as(leeId)).with(csrf())).andExpect(status().isNoContent());
		getMyOrder(leeId).andExpectAll(error(404, "PARTICIPATION_NOT_FOUND"));
	}

	@Test
	void showsHostOwnOrder() throws Exception {
		putOrder(kimId, order(item(101, 2)));

		getMyOrder(kimId).andExpectAll(status().isOk(), jsonPath("$.totalQuantity").value(2));
	}

	// 권한표 8·9장: 내 주문과 전체 주문은 모집 상태와 관계없이 조회할 수 있다.
	@Test
	void showsOrdersAfterCloseAndCancel() throws Exception {
		putOrder(leeId, order(item(101, 1)));

		mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/close").with(as(kimId)).with(csrf()))
				.andExpect(status().isOk());
		getMyOrder(leeId).andExpect(status().isOk());
		getHostOrders(kimId).andExpect(jsonPath("$.participants.length()").value(1));

		mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/cancel").with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"사유\"}")).andExpect(status().isOk());
		getMyOrder(leeId).andExpect(status().isOk());
		getHostOrders(kimId).andExpect(jsonPath("$.totalQuantity").value(1));
	}

	// 참여자는 닉네임으로만 표시하고 회원 ID와 이메일은 응답하지 않는다.
	@Test
	void showsAllOrdersToHostWithNicknamesOnly() throws Exception {
		putOrder(kimId, order(item(101, 1)));
		putOrder(leeId, order(item(100, 2, 5000)));
		putOrder(parkId, order(item(100, 1, 5000), item(101, 1)));

		getHostOrders(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.length()").value(5),
				jsonPath("$.participants[*].nickname").value(contains("kim", "lee", "park")),
				jsonPath("$.participants[*].host").value(contains(true, false, false)),
				jsonPath("$.participants[0].length()").value(5),
				jsonPath("$.participants[2].items.length()").value(2),
				jsonPath("$.participants[2].totalQuantity").value(2),
				jsonPath("$.participants[2].expectedAmount").value(4500),
				// 조합별 합계는 처음 주문된 순서다: 크로플(kim) → 아메리카노 HOT(lee)
				jsonPath("$.menuTotals[*].menuId").value(contains(101, 100)),
				jsonPath("$.menuTotals[0].totalQuantity").value(2),
				jsonPath("$.menuTotals[0].expectedAmount").value(6000),
				jsonPath("$.menuTotals[1].totalQuantity").value(3),
				jsonPath("$.menuTotals[1].options[0].optionName").value("HOT"),
				jsonPath("$.menuTotals[1].length()").value(5),
				jsonPath("$.totalQuantity").value(5),
				jsonPath("$.expectedAmount").value(10500),
				content().string(not(containsString("example.com"))),
				content().string(not(containsString("memberId"))));
	}

	// 같은 조합이라도 참여자마다 주문 시점의 가격이 다르면 각자의 스냅샷 금액을 더한다.
	@Test
	void sumsSnapshotAmountsForSameCombination() throws Exception {
		putOrder(leeId, order(item(100, 2, 5000, 5010)));
		changeCatalog();
		putOrder(parkId, order(item(100, 1, 5010, 5000)));

		getHostOrders(kimId).andExpectAll(
				jsonPath("$.participants[0].items[0].unitPrice").value(2000),
				jsonPath("$.participants[1].items[0].menuName").value("바뀐 이름"),
				jsonPath("$.participants[1].items[0].unitPrice").value(2500),
				jsonPath("$.menuTotals.length()").value(1),
				jsonPath("$.menuTotals[0].menuName").value("아메리카노"),
				jsonPath("$.menuTotals[0].options[*].optionId").value(contains(5000, 5010)),
				jsonPath("$.menuTotals[0].options[1].optionName").value("1샷"),
				jsonPath("$.menuTotals[0].totalQuantity").value(3),
				jsonPath("$.menuTotals[0].expectedAmount").value(6500),
				jsonPath("$.expectedAmount").value(6500));
	}

	// 먼저 참여한 lee가 나중에 같은 조합을 추가하면, 그 조합의 최초 주문은 park의 품목이다(참여 순서 ≠ 품목 주문 순서).
	@Test
	void usesEarliestOrderedItemAcrossParticipants() throws Exception {
		putOrder(leeId, order(item(101, 1)));
		putOrder(parkId, order(item(100, 1, 5000, 5010)));
		changeCatalog();
		putOrder(leeId, order(item(101, 1), item(100, 2, 5010, 5000)));

		getHostOrders(kimId).andExpectAll(
				// 참여자 순서는 참여 순 그대로다.
				jsonPath("$.participants[*].nickname").value(contains("lee", "park")),
				jsonPath("$.participants[0].items[1].menuName").value("바뀐 이름"),
				jsonPath("$.participants[0].items[1].unitPrice").value(2500),
				// 조합 순서와 표시 스냅샷은 품목 주문 순: 크로플(lee) → 아메리카노 HOT+1샷(park, 변경 전)
				jsonPath("$.menuTotals[*].menuId").value(contains(101, 100)),
				jsonPath("$.menuTotals[1].menuName").value("아메리카노"),
				jsonPath("$.menuTotals[1].options[1].optionName").value("1샷"),
				jsonPath("$.menuTotals[1].totalQuantity").value(3),
				jsonPath("$.menuTotals[1].expectedAmount").value(7000));
	}

	// lee가 먼저 참여했지만 나중에 주문을 ICE로 바꿨다. 품목 주문 순은 HOT(park) → ICE(lee)이므로 조합도 그 순서다.
	@Test
	void ordersMenuTotalsByFirstOrderedItem() throws Exception {
		putOrder(leeId, order(item(101, 1)));
		putOrder(parkId, order(item(100, 1, 5000)));
		putOrder(leeId, order(item(100, 1, 5001)));

		getHostOrders(kimId).andExpectAll(
				jsonPath("$.participants[0].items[0].menuId").value(100),
				jsonPath("$.menuTotals[*].options[0].optionName").value(contains("HOT", "ICE")));
	}

	@Test
	void showsEmptyOrdersToHost() throws Exception {
		getHostOrders(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.participants.length()").value(0),
				jsonPath("$.menuTotals.length()").value(0),
				jsonPath("$.totalQuantity").value(0),
				jsonPath("$.expectedAmount").value(0));
	}

	// 다른 참여자의 주문은 담당자만 본다(권한표 5장).
	@Test
	void allowsOnlyHostToSeeAllOrders() throws Exception {
		putOrder(leeId, order(item(101, 1)));

		getHostOrders(leeId).andExpectAll(error(403, "ACCESS_DENIED"));
		getHostOrders(parkId).andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(get(hostOrdersPath(recruitmentId))).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get(hostOrdersPath(999999)).with(as(kimId))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
	}

	// 참여자 수와 관계없이 쿼리 수가 같아야 한다(N+1 없음).
	@Test
	void runsFixedNumberOfQueries() throws Exception {
		putOrder(leeId, order(item(100, 2, 5000, 5010), item(101, 1)));
		putOrder(parkId, order(item(100, 1, 5001)));

		long myOrder = statementsFor(myOrderPath(recruitmentId), leeId);
		long hostOrdersWithTwo = statementsFor(hostOrdersPath(recruitmentId), kimId);
		for (long memberId : moreParticipants(6)) {
			putOrder(memberId, order(item(100, 1, 5000, 5011), item(101, 1)));
		}
		long hostOrdersWithEight = statementsFor(hostOrdersPath(recruitmentId), kimId);

		assertThat(myOrder).isEqualTo(3);
		assertThat(hostOrdersWithTwo).isEqualTo(3);
		assertThat(hostOrdersWithEight).isEqualTo(hostOrdersWithTwo);
	}

	private List<Long> moreParticipants(int count) {
		List<Long> ids = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			ids.add(fixture.member("extra" + i + "@example.com", "extra" + i));
		}
		return ids;
	}

	private long statementsFor(String path, long memberId) throws Exception {
		statistics.clear();
		mockMvc.perform(get(path).with(as(memberId))).andExpect(status().isOk());
		return statistics.getPrepareStatementCount();
	}

	/** 메뉴 100과 옵션 5010의 이름·가격을 바꾼다. 이후 새 주문만 바뀐 값을 쓴다. */
	private void changeCatalog() {
		jdbcTemplate.update("UPDATE menu SET name = '바뀐 이름', base_price = 1800 WHERE id = 100");
		jdbcTemplate.update("UPDATE menu_option SET name = '바뀐 샷', extra_price = 700 WHERE id = 5010");
	}

	private void putOrder(long memberId, String body) throws Exception {
		mockMvc.perform(put(myOrderPath(recruitmentId)).with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk());
	}

	private ResultActions getMyOrder(long memberId) throws Exception {
		return mockMvc.perform(get(myOrderPath(recruitmentId)).with(as(memberId)));
	}

	private ResultActions getHostOrders(long memberId) throws Exception {
		return mockMvc.perform(get(hostOrdersPath(recruitmentId)).with(as(memberId)));
	}

	private static String myOrderPath(long recruitmentId) {
		return "/api/recruitments/" + recruitmentId + "/participations/me";
	}

	private static String hostOrdersPath(long recruitmentId) {
		return "/api/recruitments/" + recruitmentId + "/orders";
	}

	private static RequestPostProcessor as(long memberId) {
		return asActor(memberId);
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
