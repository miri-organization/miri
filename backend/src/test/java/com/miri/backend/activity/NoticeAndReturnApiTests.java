package com.miri.backend.activity;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.SqlCapture;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 담당자 공지와 예상 복귀 시각 변경(공지·내 활동 정책 2·3장).
 *
 * <pre>
 * 담당자 kim, 참여자 lee(크로플 1), 비참여 회원 choi. 마감 05:30Z, 현재 05:00Z, 복귀 06:00Z
 * </pre>
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
		+ "com.miri.backend.recruitment.SqlCapture")
@Import(TestcontainersConfiguration.class)
class NoticeAndReturnApiTests {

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
	private PurchaseService purchaseService;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long choiId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() throws Exception {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		leeId = fixture.member("lee@example.com", "lee");
		choiId = fixture.member("choi@example.com", "choi");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(kimId, new RecruitmentRequest("제목", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 6)).recruitmentId();
		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// ── 공지 ──

	@Test
	void savesNoticeAndShowsItOnlyToHostAndParticipants() throws Exception {
		notice(kimId, "{\"body\":\" 10분 늦어요\\r\\n2층 로비로 와 주세요 \"}").andExpectAll(
				status().isOk(),
				jsonPath("$.notice.body").value("10분 늦어요\n2층 로비로 와 주세요"),
				jsonPath("$.notice.updatedAt").value("2026-12-01T05:00:00Z"),
				jsonPath("$.viewerRole").value("HOST"));

		detail(kimId).andExpect(jsonPath("$.notice.body").value("10분 늦어요\n2층 로비로 와 주세요"));
		detail(leeId).andExpectAll(jsonPath("$.viewerRole").value("PARTICIPANT"),
				jsonPath("$.notice.updatedAt").value("2026-12-01T05:00:00Z"));
		detail(choiId).andExpectAll(jsonPath("$.viewerRole").value("MEMBER"), jsonPath("$", hasKey("notice")),
				jsonPath("$.notice").value(nullValue()));
		mockMvc.perform(get(base())).andExpectAll(jsonPath("$.viewerRole").value("GUEST"), jsonPath("$", hasKey("notice")),
				jsonPath("$.notice").value(nullValue()));
		// 목록에는 공지를 넣지 않는다.
		String list = mockMvc.perform(get("/api/recruitments")).andReturn().getResponse().getContentAsString();
		assertThat(list).doesNotContain("notice").doesNotContain("로비");
		assertThat(noticeRow()).containsEntry("notice_body", "10분 늦어요\n2층 로비로 와 주세요");
	}

	// K6: 같은 내용으로 다시 저장해도 수정 시각을 갱신한다. 교체만 있고 삭제는 없다(H4).
	@Test
	void replacesNoticeAndRefreshesUpdatedAt() throws Exception {
		notice(kimId, body("첫 공지")).andExpect(status().isOk());
		CLOCK.advance(Duration.ofMinutes(5));
		notice(kimId, body("첫 공지")).andExpect(jsonPath("$.notice.updatedAt").value("2026-12-01T05:05:00Z"));
		CLOCK.advance(Duration.ofMinutes(5));

		notice(kimId, body("바뀐 공지")).andExpectAll(jsonPath("$.notice.body").value("바뀐 공지"),
				jsonPath("$.notice.updatedAt").value("2026-12-01T05:10:00Z"));
		notice(kimId, body("")).andExpectAll(error(400, "INVALID_NOTICE"));
		assertThat(noticeRow()).containsEntry("notice_body", "바뀐 공지");
	}

	// H5: OPEN~PURCHASE_CONFIRMED에서 쓸 수 있고, 판매 중단 카페에서도 된다.
	@Test
	void allowsNoticeUntilPurchaseConfirmed() throws Exception {
		fixture.setCafeActive(OrderTestData.CAFE, false);
		notice(kimId, body("OPEN")).andExpect(status().isOk());
		recruitmentService.close(kimId, recruitmentId);
		notice(kimId, body("CLOSED")).andExpect(status().isOk());
		purchaseService.start(kimId, recruitmentId);
		notice(kimId, body("PURCHASING")).andExpect(status().isOk());
		confirm();
		notice(kimId, body("PURCHASE_CONFIRMED")).andExpect(jsonPath("$.notice.body").value("PURCHASE_CONFIRMED"));

		purchaseService.complete(kimId, recruitmentId);
		notice(kimId, body("COMPLETED")).andExpectAll(error(409, "RECRUITMENT_ENDED"));
		assertThat(noticeRow()).containsEntry("notice_body", "PURCHASE_CONFIRMED");
		// 완료 후에도 참여자는 공지를 본다.
		detail(leeId).andExpect(jsonPath("$.notice.body").value("PURCHASE_CONFIRMED"));
	}

	// 취소된 모집은 공지를 바꿀 수 없지만 참여 행이 남으므로 참여자는 계속 본다.
	@Test
	void keepsNoticeVisibleToParticipantsOfCancelledRecruitment() throws Exception {
		notice(kimId, body("우천 시 1층")).andExpect(status().isOk());
		recruitmentService.cancel(kimId, recruitmentId, new CancelRequest("휴무"));

		notice(kimId, body("다시")).andExpectAll(error(409, "RECRUITMENT_ENDED"));
		detail(leeId).andExpectAll(jsonPath("$.viewerRole").value("PARTICIPANT"),
				jsonPath("$.notice.body").value("우천 시 1층"));
	}

	// 마감 전에 철회하면 참여 행이 지워져 MEMBER가 되고 공지를 볼 수 없다.
	@Test
	void hidesNoticeFromWithdrawnMember() throws Exception {
		notice(kimId, body("공지")).andExpect(status().isOk());
		mockMvc.perform(delete(base() + "/participations/me").with(as(leeId)).with(csrf()))
				.andExpect(status().isNoContent());

		detail(leeId).andExpectAll(jsonPath("$.viewerRole").value("MEMBER"), jsonPath("$.notice").value(nullValue()));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"body\":\"\"}", "{\"body\":\"   \"}", "{\"body\":\"공지\\t탭\"}",
			"{\"body\":\"공지\\u2028줄\"}", "{\"body\":\"\\u2029공지\"}", "{\"body\":\"공지\\r\"}" })
	void rejectsInvalidNotice(String requestBody) throws Exception {
		notice(kimId, requestBody).andExpectAll(error(400, "INVALID_NOTICE"));
		assertThat(noticeRow()).containsEntry("notice_body", null);
	}

	@Test
	void limitsNoticeLength() throws Exception {
		notice(kimId, body("가".repeat(501))).andExpectAll(error(400, "INVALID_NOTICE"));
		notice(kimId, body("☕".repeat(500))).andExpect(status().isOk());
	}

	// body는 JSON 문자열 토큰만 받는다. 숫자·불리언·배열·객체·null·누락은 400이고 기존 공지와 수정 시각이 그대로다.
	@ParameterizedTest
	@ValueSource(strings = { "{\"body\":123}", "{\"body\":1.5}", "{\"body\":true}", "{\"body\":false}",
			"{\"body\":[\"공지\"]}", "{\"body\":[]}", "{\"body\":{\"text\":\"공지\"}}", "{\"body\":null}", "{}", "[]" })
	void rejectsMalformedNoticeRequest(String requestBody) throws Exception {
		notice(kimId, body("기존 공지")).andExpect(status().isOk());
		Map<String, Object> before = noticeRow();
		CLOCK.advance(Duration.ofMinutes(5));

		notice(kimId, requestBody).andExpectAll(error(400, "INVALID_INPUT"));
		assertThat(noticeRow()).isEqualTo(before);
	}

	// 문자열이면 숫자·불리언처럼 보여도 그대로 공지다.
	@ParameterizedTest
	@ValueSource(strings = { "123", "true" })
	void acceptsStringsThatLookLikeOtherTypes(String text) throws Exception {
		notice(kimId, body(text)).andExpectAll(status().isOk(), jsonPath("$.notice.body").value(text));
		assertThat(noticeRow()).containsEntry("notice_body", text);
	}

	@Test
	void requiresHostForNoticeAndReturnChange() throws Exception {
		notice(leeId, body("공지")).andExpectAll(error(403, "ACCESS_DENIED"));
		notice(choiId, body("공지")).andExpectAll(error(403, "ACCESS_DENIED"));
		changeReturn(leeId, "2026-12-01T15:10:00+09:00").andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(put(base() + "/notice").with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body("공지")))
				.andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(put(base() + "/notice").with(as(kimId)).contentType(MediaType.APPLICATION_JSON)
				.content(body("공지"))).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));
		mockMvc.perform(put("/api/recruitments/" + (recruitmentId + 1000) + "/notice").with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body("공지"))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		assertThat(noticeRow()).containsEntry("notice_body", null);
	}

	// 모집글 행 잠금이 트랜잭션의 첫 SQL이고, 참여·품목은 읽지 않는다.
	@Test
	void locksRecruitmentRowFirst() throws Exception {
		SqlCapture.clear();
		notice(kimId, body("공지")).andExpect(status().isOk());
		assertLockedFirst();

		SqlCapture.clear();
		changeReturn(kimId, "2026-12-01T15:10:00+09:00").andExpect(status().isOk());
		assertLockedFirst();
	}

	// ── 예상 복귀 시각 ──

	// OPEN은 수정 API와 같은 R2 규칙: 마감 < 복귀 ≤ 마감 + 24시간. 다른 참여자가 있어도 바꿀 수 있다.
	@Test
	void changesReturnBeforeDeadlineWithOpenRule() throws Exception {
		changeReturn(kimId, "2026-12-01T14:30:01+09:00").andExpectAll(
				status().isOk(),
				jsonPath("$.expectedReturnAt").value("2026-12-01T05:30:01Z"),
				jsonPath("$.status").value("OPEN"));
		changeReturn(kimId, "2026-12-02T14:30:00+09:00").andExpect(status().isOk());

		changeReturn(kimId, "2026-12-01T14:30:00+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));
		changeReturn(kimId, "2026-12-02T14:30:01+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));
		assertThat(returnAt()).isEqualTo("2026-12-02 05:30:00.000000");
	}

	// 수동 마감은 closed_at 기준이다. 일찍 마감했으면 마감 시각 이전 복귀도 현재 이후면 된다(Q3).
	@Test
	void changesReturnAfterManualCloseFromClosedAt() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		CLOCK.advance(Duration.ofMinutes(10));

		changeReturn(kimId, "2026-12-01T14:20:00+09:00").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("CLOSED"),
				jsonPath("$.expectedReturnAt").value("2026-12-01T05:20:00Z"));
		changeReturn(kimId, "2026-12-02T14:00:00+09:00").andExpect(status().isOk());

		changeReturn(kimId, "2026-12-02T14:00:01+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));
		changeReturn(kimId, "2026-12-01T14:10:00+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));
	}

	// 시간 마감은 closed_at이 NULL이므로 deadline_at 기준이다. 변경은 상태 전이가 아니라 마감을 기록하지 않는다.
	@Test
	void changesReturnAfterTimeCloseFromDeadline() throws Exception {
		CLOCK.set(DEADLINE.toInstant().plusSeconds(60));

		changeReturn(kimId, "2026-12-02T14:30:00+09:00").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("CLOSED"),
				jsonPath("$.closedAt").value("2026-12-01T05:30:00Z"));
		changeReturn(kimId, "2026-12-02T14:30:01+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));

		assertThat(jdbcTemplate.queryForMap("SELECT status, closed_at FROM recruitment WHERE id = ?", recruitmentId))
				.containsEntry("status", "OPEN").containsEntry("closed_at", null);
	}

	// 보완: 실제 마감 후 24시간이 지나면 변경할 수 없다(K3).
	@Test
	void rejectsReturnChangeAfterWindow() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		CLOCK.set(NOW.plus(Duration.ofHours(24)));

		changeReturn(kimId, "2026-12-02T15:00:00+09:00").andExpectAll(error(400, "INVALID_EXPECTED_RETURN"));
		assertThat(returnAt()).isEqualTo("2026-12-01 06:00:00.000000");
	}

	@Test
	void allowsReturnChangeUntilPurchaseConfirmed() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		purchaseService.start(kimId, recruitmentId);
		changeReturn(kimId, "2026-12-01T14:40:00+09:00").andExpect(jsonPath("$.status").value("PURCHASING"));
		confirm();
		changeReturn(kimId, "2026-12-01T14:50:00+09:00").andExpect(jsonPath("$.status").value("PURCHASE_CONFIRMED"));

		purchaseService.complete(kimId, recruitmentId);
		changeReturn(kimId, "2026-12-01T15:00:00+09:00").andExpectAll(error(409, "RECRUITMENT_ENDED"));
		assertThat(returnAt()).isEqualTo("2026-12-01 05:50:00.000000");
	}

	@Test
	void rejectsReturnChangeOfCancelledRecruitment() throws Exception {
		recruitmentService.cancel(kimId, recruitmentId, new CancelRequest("휴무"));

		changeReturn(kimId, "2026-12-01T15:10:00+09:00").andExpectAll(error(409, "RECRUITMENT_ENDED"));
	}

	// 시각 형식은 모집 요청과 같고 초 단위로 자른다.
	@Test
	void truncatesReturnToSeconds() throws Exception {
		changeReturn(kimId, "2026-12-01T15:10:30.789+09:00").andExpect(jsonPath("$.expectedReturnAt")
				.value("2026-12-01T06:10:30Z"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"expectedReturnAt\":null}", "{\"expectedReturnAt\":1764570600000}",
			"{\"expectedReturnAt\":\"2026-12-01T15:10:00\"}", "{\"expectedReturnAt\":\"2026-12-01\"}" })
	void rejectsMalformedReturnRequest(String requestBody) throws Exception {
		mockMvc.perform(patch(base() + "/expected-return").with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(requestBody)).andExpectAll(error(400, "INVALID_INPUT"));
		assertThat(returnAt()).isEqualTo("2026-12-01 06:00:00.000000");
	}

	// ── helpers ──

	private void confirm() {
		purchaseService.applyAll(kimId, recruitmentId, new ApplyAllRequest(false));
		long participation = jdbcTemplate.queryForObject("SELECT id FROM participation WHERE member_id = ?", Long.class,
				leeId);
		purchaseService.saveAmounts(kimId, recruitmentId,
				new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participation, 3000))));
		purchaseService.confirm(kimId, recruitmentId);
	}

	private ResultActions notice(long memberId, String requestBody) throws Exception {
		return mockMvc.perform(put(base() + "/notice").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(requestBody));
	}

	private ResultActions changeReturn(long memberId, String time) throws Exception {
		return mockMvc.perform(patch(base() + "/expected-return").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"expectedReturnAt\":\"" + time + "\"}"));
	}

	private ResultActions detail(long memberId) throws Exception {
		return mockMvc.perform(get(base()).with(as(memberId)));
	}

	private ResultActions putOrder(long memberId, String requestBody) throws Exception {
		return mockMvc.perform(put(base() + "/participations/me").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(requestBody));
	}

	private Map<String, Object> noticeRow() {
		return jdbcTemplate.queryForMap("SELECT notice_body, notice_updated_at FROM recruitment WHERE id = ?",
				recruitmentId);
	}

	private String returnAt() {
		return jdbcTemplate.queryForObject("SELECT CAST(expected_return_at AS CHAR) FROM recruitment WHERE id = ?",
				String.class, recruitmentId);
	}

	private String base() {
		return "/api/recruitments/" + recruitmentId;
	}

	private static String body(String text) {
		return "{\"body\":\"" + text + "\"}";
	}

	private static void assertLockedFirst() {
		List<String> statements = SqlCapture.statements();
		assertThat(statements.getFirst()).contains("for update").contains("from recruitment").doesNotContain("join");
		assertThat(statements).noneMatch(sql -> sql.contains("from participation") || sql.contains("from order_item"));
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
