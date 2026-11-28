package com.miri.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.SqlCapture;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 내 활동(공지·내 활동 정책 4장). 현재 05:00Z이고, 마감은 이름 뒤 숫자(분) 순서로 늦다.
 *
 * <pre>
 * kim 작성: a10(OPEN, kim 1 + lee 2), b40(OPEN에서 취소), c50(lee 구매 후 COMPLETED)
 * park 작성: d20(OPEN, lee 1), e25(lee 철회), f30(PURCHASING, lee 0 기록), g60(lee 0, park 1로 COMPLETED), h70(lee 참여 후 취소)
 * 완료 순서: c50 → g60, 취소 순서: b40 → h70
 * </pre>
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
		+ "com.miri.backend.recruitment.SqlCapture")
@Import(TestcontainersConfiguration.class)
class MyActivityApiTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime BASE_DEADLINE = OffsetDateTime.parse("2026-12-01T14:00:00+09:00");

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
	private ParticipationService participationService;

	@Autowired
	private PurchaseService purchaseService;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long parkId;

	private long choiId;

	private long a10;

	private long b40;

	private long c50;

	private long d20;

	private long f30;

	private long g60;

	private long h70;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		leeId = fixture.member("lee@example.com", "lee");
		parkId = fixture.member("park@example.com", "park");
		choiId = fixture.member("choi@example.com", "choi");
		OrderTestData.catalog(jdbcTemplate);

		a10 = create(kimId, 10);
		order(kimId, a10, 1);
		order(leeId, a10, 2);
		b40 = create(kimId, 40);
		c50 = create(kimId, 50);
		order(leeId, c50, 2);
		d20 = create(parkId, 20);
		order(leeId, d20, 1);
		long e25 = create(parkId, 25);
		order(leeId, e25, 1);
		participationService.withdraw(leeId, e25);
		f30 = create(parkId, 30);
		order(leeId, f30, 2);
		g60 = create(parkId, 60);
		order(leeId, g60, 1);
		order(parkId, g60, 1);
		h70 = create(parkId, 70);
		order(leeId, h70, 1);

		recruitmentService.cancel(kimId, b40, new CancelRequest("휴무"));
		CLOCK.advance(Duration.ofMinutes(1));
		// c50: lee가 정상 구매 후 완료
		start(kimId, c50);
		purchaseService.applyAll(kimId, c50, new ApplyAllRequest(false));
		purchaseService.saveAmounts(kimId, c50, new PurchaseAmountsRequest(
				List.of(new PurchaseAmountsRequest.Item(participationOf(leeId, c50), 6000))));
		purchaseService.confirm(kimId, c50);
		purchaseService.complete(kimId, c50);
		CLOCK.advance(Duration.ofMinutes(1));
		// g60: 담당자 park 음료만 구매해 완료(전달할 음료 없음)
		start(parkId, g60);
		purchaseService.recordItems(parkId, g60, new PurchaseItemsRequest(List.of(
				new PurchaseItemsRequest.Item(itemOf(leeId, g60), 0, "품절"),
				new PurchaseItemsRequest.Item(itemOf(parkId, g60), 1, null))));
		purchaseService.confirm(parkId, g60);
		purchaseService.complete(parkId, g60);
		CLOCK.advance(Duration.ofMinutes(1));
		// f30: 구매 중이며 lee 수량을 0으로 기록했지만 확정 전이다
		start(parkId, f30);
		purchaseService.recordItems(parkId, f30, new PurchaseItemsRequest(List.of(
				new PurchaseItemsRequest.Item(itemOf(leeId, f30), 0, "품절"))));
		recruitmentService.cancel(parkId, h70, new CancelRequest("휴무"));
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 진행 중은 마감 임박 순. 철회한 모집(e25)은 없고, lee가 참여한 kim의 모집(a10)은 참여한 모집에 나온다.
	@Test
	void listsJoinedOngoingByDeadline() throws Exception {
		activity(leeId, "joined", "ongoing").andExpectAll(
				status().isOk(),
				jsonPath("$.relation").value("joined"),
				jsonPath("$.bucket").value("ongoing"),
				jsonPath("$.items[*].recruitmentId", contains((int) a10, (int) d20, (int) f30)),
				jsonPath("$.items[0].hostNickname").value("kim"),
				jsonPath("$.items[0].myQuantity").value(2),
				jsonPath("$.items[0].orderedQuantity").value(3),
				jsonPath("$.items[0].cafe.name").value("가천커피"),
				jsonPath("$.items[2].status").value("PURCHASING"),
				jsonPath("$.items[2].myQuantity").value(2),
				jsonPath("$.counts.ongoing").value(3),
				jsonPath("$.counts.done").value(2),
				jsonPath("$.counts.cancelled").value(1),
				jsonPath("$.hasNext").value(false));
	}

	// 보완: 확정 전(PURCHASING)에는 실제 수량을 0으로 기록했어도 nothingToDeliver를 계산하지 않는다.
	@Test
	void hidesNothingToDeliverBeforeConfirmation() throws Exception {
		activity(leeId, "joined", "ongoing").andExpectAll(
				jsonPath("$.items[0].nothingToDeliver").value(nullValue()),
				jsonPath("$.items[2].nothingToDeliver").value(nullValue()));
	}

	// 완료는 완료 시각 역순. 담당자 음료만 산 g60은 전달할 음료가 없다.
	@Test
	void listsJoinedDoneByCompletionTime() throws Exception {
		activity(leeId, "joined", "done").andExpectAll(
				jsonPath("$.items[*].recruitmentId", contains((int) g60, (int) c50)),
				jsonPath("$.items[0].status").value("COMPLETED"),
				jsonPath("$.items[0].nothingToDeliver").value(true),
				jsonPath("$.items[1].nothingToDeliver").value(false),
				jsonPath("$.items[0].myQuantity").value(1));
	}

	// 취소는 취소 시각 역순. 취소 직전까지 참여한 모집이 남는다(BP-21).
	@Test
	void listsJoinedCancelled() throws Exception {
		activity(leeId, "joined", "cancelled").andExpectAll(
				jsonPath("$.items[*].recruitmentId", contains((int) h70)),
				jsonPath("$.items[0].status").value("CANCELLED"),
				jsonPath("$.items[0].nothingToDeliver").value(nullValue()));
	}

	// 작성한 모집: 담당자 본인 주문 수량을 보여 주고, 본인 주문이 없으면 0이다(K2).
	@ParameterizedTest
	@CsvSource({ "ongoing, a10, 1", "done, c50, 0", "cancelled, b40, 0" })
	void listsHostedByBucket(String bucket, String name, int myQuantity) throws Exception {
		long id = switch (name) {
			case "a10" -> a10;
			case "c50" -> c50;
			default -> b40;
		};

		activity(kimId, "hosted", bucket).andExpectAll(
				jsonPath("$.items[*].recruitmentId", contains((int) id)),
				jsonPath("$.items[0].myQuantity").value(myQuantity),
				jsonPath("$.items[0].hostNickname").value("kim"),
				jsonPath("$.counts.ongoing").value(1),
				jsonPath("$.counts.done").value(1),
				jsonPath("$.counts.cancelled").value(1));
	}

	// H10: 담당자 본인 주문은 작성한 모집에만 나온다. kim은 다른 모집에 참여하지 않았다.
	@Test
	void excludesOwnRecruitmentsFromJoined() throws Exception {
		activity(kimId, "joined", "ongoing").andExpectAll(
				jsonPath("$.items", empty()),
				jsonPath("$.counts.ongoing").value(0),
				jsonPath("$.counts.done").value(0),
				jsonPath("$.counts.cancelled").value(0));
		activity(choiId, "hosted", "ongoing").andExpect(jsonPath("$.items", empty()));
	}

	// K1: 기본값은 참여한 모집의 진행 중이다.
	@Test
	void defaultsToJoinedOngoing() throws Exception {
		mockMvc.perform(get("/api/members/me/recruitments").with(as(leeId))).andExpectAll(
				jsonPath("$.relation").value("joined"),
				jsonPath("$.bucket").value("ongoing"),
				jsonPath("$.items.length()").value(3));
	}

	// 다른 참여자의 주문·금액과 회원 ID·이메일을 보내지 않는다.
	@Test
	void exposesNoOtherMemberData() throws Exception {
		String body = activity(leeId, "joined", "done").andReturn().getResponse().getContentAsString();

		assertThat(body).doesNotContain("@example.com").doesNotContain("memberId").doesNotContain("requestedAmount")
				.doesNotContain("6000").doesNotContain("participationId");
	}

	// 시간 마감된 모집도 진행 중이며 상태는 논리 상태(CLOSED)다. 판매 중단 카페도 나온다.
	@Test
	void showsLogicalStatusAndInactiveCafe() throws Exception {
		fixture.setCafeActive(OrderTestData.CAFE, false);
		CLOCK.set(BASE_DEADLINE.toInstant().plus(Duration.ofMinutes(25)));

		activity(leeId, "joined", "ongoing").andExpectAll(
				jsonPath("$.items[0].status").value("CLOSED"),
				jsonPath("$.items[1].status").value("CLOSED"),
				jsonPath("$.items[2].status").value("PURCHASING"),
				jsonPath("$.items[0].cafe.active").value(false));
	}

	@Test
	void pagesWithSlice() throws Exception {
		mockMvc.perform(request(leeId, "joined", "ongoing").param("size", "2")).andExpectAll(
				jsonPath("$.items[*].recruitmentId", contains((int) a10, (int) d20)),
				jsonPath("$.hasNext").value(true),
				jsonPath("$.counts.ongoing").value(3));
		mockMvc.perform(request(leeId, "joined", "ongoing").param("size", "2").param("page", "1")).andExpectAll(
				jsonPath("$.items[*].recruitmentId", contains((int) f30)),
				jsonPath("$.hasNext").value(false));
	}

	// 목록, 개수, 내 주문 수량, 전달할 음료 없음의 4개다. 확정·완료 모집이 없으면 마지막 쿼리를 생략한다.
	@Test
	void readsActivityWithFixedQueries() throws Exception {
		SqlCapture.clear();
		activity(leeId, "joined", "done").andExpect(status().isOk());
		assertThat(SqlCapture.statements()).hasSize(4);

		SqlCapture.clear();
		activity(leeId, "joined", "cancelled").andExpect(status().isOk());
		assertThat(SqlCapture.statements()).hasSize(3);
	}

	@ParameterizedTest
	@CsvSource({ "relation, mine", "relation, HOSTED", "bucket, all", "page, -1", "size, 0", "size, 51", "page, x" })
	void rejectsInvalidParameters(String name, String value) throws Exception {
		mockMvc.perform(get("/api/members/me/recruitments").with(as(leeId)).param(name, value))
				.andExpectAll(error(400, "INVALID_INPUT"));
	}

	// 기본값은 파라미터를 생략했을 때만 쓴다. 명시한 빈 값과 공백만 있는 값은 400이다.
	@ParameterizedTest
	@MethodSource("blankParameters")
	void rejectsBlankParameters(String name, String value) throws Exception {
		mockMvc.perform(get("/api/members/me/recruitments").with(as(leeId)).param(name, value))
				.andExpectAll(error(400, "INVALID_INPUT"));
	}

	static Stream<Arguments> blankParameters() {
		return Stream.of("relation", "bucket", "page", "size")
				.flatMap(name -> Stream.of("", " ", " \t ").map(value -> Arguments.of(name, value)));
	}

	// 일부만 생략하면 생략한 파라미터에만 기본값을 쓴다.
	@Test
	void defaultsOnlyOmittedParameters() throws Exception {
		mockMvc.perform(get("/api/members/me/recruitments").with(as(leeId)).param("size", "2")).andExpectAll(
				jsonPath("$.relation").value("joined"),
				jsonPath("$.bucket").value("ongoing"),
				jsonPath("$.page").value(0),
				jsonPath("$.size").value(2),
				jsonPath("$.items.length()").value(2));
		mockMvc.perform(get("/api/members/me/recruitments").with(as(kimId)).param("relation", "hosted"))
				.andExpectAll(jsonPath("$.relation").value("hosted"), jsonPath("$.bucket").value("ongoing"),
						jsonPath("$.size").value(20));
	}

	@Test
	void requiresLogin() throws Exception {
		mockMvc.perform(get("/api/members/me/recruitments")).andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	// ── helpers ──

	private long create(long hostId, int deadlineMinutes) {
		OffsetDateTime deadline = BASE_DEADLINE.plusMinutes(deadlineMinutes);
		return recruitmentService.create(hostId, new RecruitmentRequest("제목" + deadlineMinutes, OrderTestData.CAFE,
				"장소", deadline, deadline.plusMinutes(30), 10)).recruitmentId();
	}

	private void order(long memberId, long recruitmentId, int quantity) {
		participationService.replaceMyOrder(memberId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), quantity))));
	}

	private void start(long hostId, long recruitmentId) {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	private long participationOf(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private long itemOf(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForObject("SELECT i.id FROM order_item i JOIN participation p ON p.id = "
				+ "i.participation_id WHERE p.recruitment_id = ? AND p.member_id = ?", Long.class, recruitmentId, memberId);
	}

	private ResultActions activity(long memberId, String relation, String bucket) throws Exception {
		return mockMvc.perform(request(memberId, relation, bucket));
	}

	private static MockHttpServletRequestBuilder request(long memberId, String relation, String bucket) {
		return get("/api/members/me/recruitments").with(as(memberId)).param("relation", relation).param("bucket", bucket);
	}

	private static RequestPostProcessor as(long memberId) {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(memberId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
