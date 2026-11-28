package com.miri.backend.purchase;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.SqlCapture;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 구매 시작, 실제 구매 수량·사유, 정상 구매 일괄 반영, PURCHASING 취소, 담당자 구매 시트(구매 정책 3~7·9장).
 *
 * <pre>
 * 담당자 kim: 크로플 1
 * lee: 아메리카노(HOT) 2 [1500], 크로플 1 [3000]
 * park: 크로플 2 [3000]
 * </pre>
 */
@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
		+ "com.miri.backend.recruitment.SqlCapture")
@Import(TestcontainersConfiguration.class)
class PurchaseApiTests {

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

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long parkId;

	private long choiId;

	private long recruitmentId;

	private long leeCoffee;

	private long leeCroffle;

	private long parkCroffle;

	private long kimCroffle;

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
		parkId = fixture.member("park@example.com", "park");
		choiId = fixture.member("choi@example.com", "choi");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(kimId, recruitment(10)).recruitmentId();
		putOrder(recruitmentId, leeId, order(item(100, 2, 5000), item(101, 1)));
		putOrder(recruitmentId, parkId, order(item(101, 2)));
		putOrder(recruitmentId, kimId, order(item(101, 1)));
		leeCoffee = itemId(leeId, 100);
		leeCroffle = itemId(leeId, 101);
		parkCroffle = itemId(parkId, 101);
		kimCroffle = itemId(kimId, 101);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// ── 구매 시작 ──

	@Test
	void startsPurchaseAfterManualClose() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		CLOCK.advance(Duration.ofMinutes(5));

		start(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.closedAt").value("2026-12-01T05:00:00Z"),
				jsonPath("$.purchaseStartedAt").value("2026-12-01T05:05:00Z"),
				jsonPath("$.confirmedAt").value(nullValue()),
				jsonPath("$.completedAt").value(nullValue()),
				jsonPath("$.viewerRole").value("HOST"));

		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING");
		mockMvc.perform(get("/api/recruitments/" + recruitmentId)).andExpectAll(
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.purchaseStartedAt").value("2026-12-01T05:05:00Z"));
	}

	// 시간 마감은 저장 상태가 OPEN이다. 구매 시작이 마감 기록을 함께 남긴다.
	@Test
	void recordsTimeCloseWhenStartingPurchase() throws Exception {
		CLOCK.set(DEADLINE.toInstant().plusSeconds(60));

		start(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.closedAt").value("2026-12-01T05:30:00Z"),
				jsonPath("$.purchaseStartedAt").value("2026-12-01T05:31:00Z"));

		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING");
		assertThat(jdbcTemplate.queryForObject("SELECT closed_at = deadline_at AND purchase_started_at = "
				+ "'2026-12-01 05:31:00' FROM recruitment WHERE id = ?", Boolean.class, recruitmentId)).isTrue();
	}

	@Test
	void rejectsStartUnlessClosed() throws Exception {
		start(kimId).andExpectAll(error(409, "RECRUITMENT_NOT_CLOSED"));

		closeAndStart();
		start(kimId).andExpectAll(error(409, "RECRUITMENT_NOT_CLOSED"));

		cancel(kimId, "{\"reason\":\"사유\",\"confirmNoPurchase\":true}").andExpect(status().isOk());
		start(kimId).andExpectAll(error(409, "RECRUITMENT_NOT_CLOSED"));
	}

	// BP-08: 담당자 본인 주문만 있어도 구매를 시작할 수 없다.
	@Test
	void rejectsStartWithoutOtherParticipants() throws Exception {
		long hostOnly = recruitmentService.create(kimId, recruitment(5)).recruitmentId();
		putOrder(hostOnly, kimId, order(item(101, 1)));
		long empty = recruitmentService.create(kimId, recruitment(5)).recruitmentId();
		recruitmentService.close(kimId, hostOnly);
		recruitmentService.close(kimId, empty);

		start(hostOnly, kimId).andExpectAll(error(409, "NO_OTHER_PARTICIPANTS"));
		start(empty, kimId).andExpectAll(error(409, "NO_OTHER_PARTICIPANTS"));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM recruitment WHERE status = 'CLOSED' AND "
				+ "purchase_started_at IS NULL AND id IN (?, ?)", Integer.class, hostOnly, empty)).isEqualTo(2);
	}

	// CAT-06: 판매 중단 카페의 모집도 구매를 진행한다.
	@Test
	void startsPurchaseInInactiveCafe() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		fixture.setCafeActive(OrderTestData.CAFE, false);

		start(kimId).andExpectAll(status().isOk(), jsonPath("$.status").value("PURCHASING"));
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpect(status().isOk());
	}

	@Test
	void requiresHostForPurchaseActions() throws Exception {
		recruitmentService.close(kimId, recruitmentId);

		start(leeId).andExpectAll(error(403, "ACCESS_DENIED"));
		start(choiId).andExpectAll(error(403, "ACCESS_DENIED"));
		start(recruitmentId + 1000, kimId).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		mockMvc.perform(post(base(recruitmentId) + "/start").with(csrf())).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(post(base(recruitmentId) + "/start").with(as(kimId)))
				.andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		start(kimId).andExpect(status().isOk());
		patchItems(leeId, items(line(leeCoffee, 2, null))).andExpectAll(error(403, "ACCESS_DENIED"));
		applyAll(parkId, "{\"overwrite\":false}").andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(patch(base(recruitmentId) + "/items").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(items(line(leeCoffee, 2, null)))).andExpectAll(error(401, "UNAUTHENTICATED"));
		assertThat(actual(leeCoffee)).isNull();
	}

	// 모집글 행 잠금이 트랜잭션의 첫 SQL이어야 이후 조회가 잠금 뒤의 최신 데이터를 본다.
	@Test
	void locksRecruitmentRowFirst() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		SqlCapture.clear();
		start(kimId).andExpect(status().isOk());
		assertLockedFirst();

		SqlCapture.clear();
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpect(status().isOk());
		assertLockedFirst();

		SqlCapture.clear();
		applyAll(kimId, "{\"overwrite\":false}").andExpect(status().isOk());
		assertLockedFirst();
	}

	// ── 실제 구매 수량과 사유 ──

	@Test
	void recordsActualQuantitiesOfRequestedItemsOnly() throws Exception {
		closeAndStart();

		patchItems(kimId, items(line(leeCoffee, 1, " HOT 1잔만 가능 "), line(parkCroffle, 0, "품절"))).andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.participants[0].items[0].orderItemId").value(leeCoffee),
				jsonPath("$.participants[0].items[0].quantity").value(2),
				jsonPath("$.participants[0].items[0].actualQuantity").value(1),
				jsonPath("$.participants[0].items[0].shortageReason").value("HOT 1잔만 가능"),
				jsonPath("$.participants[0].items[0].result").value("PARTIAL"),
				jsonPath("$.participants[0].items[1].actualQuantity").value(nullValue()),
				jsonPath("$.participants[0].items[1].result").value("UNCONFIRMED"),
				jsonPath("$.participants[1].items[0].actualQuantity").value(0),
				jsonPath("$.participants[1].items[0].result").value("NOT_PURCHASED"),
				jsonPath("$.participants[2].items[0].result").value("UNCONFIRMED"));

		assertThat(actual(leeCoffee)).isEqualTo(1);
		assertThat(reason(leeCoffee)).isEqualTo("HOT 1잔만 가능");
		assertThat(actual(leeCroffle)).isNull();
		assertThat(actual(parkCroffle)).isZero();
		// 주문 원본은 바뀌지 않는다(PUR-07).
		assertThat(jdbcTemplate.queryForObject("SELECT quantity FROM order_item WHERE id = ?", Integer.class, leeCoffee))
				.isEqualTo(2);
		assertThat(recruitmentRow()).containsEntry("ordered_quantity", 6);
	}

	// G7: 정상 구매가 되면 보낸 사유와 관계없이 사유를 지운다. 사유 없는 부족 수량은 확정 전까지 저장할 수 있다.
	@Test
	void dropsReasonForNormalPurchaseAndAllowsMissingReason() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 1, "품절"))).andExpect(status().isOk());

		patchItems(kimId, items(line(leeCoffee, 2, "품절"), line(leeCroffle, 0, null))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].items[0].result").value("PURCHASED"),
				jsonPath("$.participants[0].items[0].shortageReason").value(nullValue()),
				jsonPath("$.participants[0].items[1].result").value("NOT_PURCHASED"),
				jsonPath("$.participants[0].items[1].shortageReason").value(nullValue()));

		assertThat(reason(leeCoffee)).isNull();
	}

	@Test
	void rejectsActualQuantityOutsideOrderedRange() throws Exception {
		closeAndStart();

		patchItems(kimId, items(line(leeCoffee, 3, null))).andExpectAll(error(400, "INVALID_ACTUAL_QUANTITY"));
		patchItems(kimId, items(line(leeCoffee, -1, null))).andExpectAll(error(400, "INVALID_ACTUAL_QUANTITY"));
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpect(status().isOk());
		patchItems(kimId, items(line(leeCoffee, 0, null))).andExpect(status().isOk());
	}

	// 다른 모집의 품목과 없는 품목은 구분하지 않는다.
	@Test
	void rejectsItemsOfOtherRecruitments() throws Exception {
		long other = recruitmentService.create(parkId, recruitment(5)).recruitmentId();
		putOrder(other, leeId, order(item(101, 1)));
		long otherItem = jdbcTemplate.queryForObject("SELECT i.id FROM order_item i JOIN participation p ON "
				+ "p.id = i.participation_id WHERE p.recruitment_id = ?", Long.class, other);
		closeAndStart();

		patchItems(kimId, items(line(leeCoffee, 2, null), line(otherItem, 1, null)))
				.andExpectAll(error(400, "INVALID_PURCHASE_TARGET"));
		patchItems(kimId, items(line(otherItem + 1000, 1, null))).andExpectAll(error(400, "INVALID_PURCHASE_TARGET"));

		assertThat(actual(leeCoffee)).isNull();
		assertThat(actual(otherItem)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{}",
			"{\"items\":[]}",
			"{\"items\":null}",
			"{\"items\":[null]}",
			"{\"items\":[{\"actualQuantity\":1}]}",
			"{\"items\":[{\"orderItemId\":%d}]}",
			"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":null}]}",
			"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":1.5}]}",
			"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":1.0}]}",
			"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":\"1\"}]}",
			"{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":true}]}",
			"{\"items\":[{\"orderItemId\":\"%d\",\"actualQuantity\":1}]}",
			"{\"items\":[{\"orderItemId\":%1$d,\"actualQuantity\":1},{\"orderItemId\":%1$d,\"actualQuantity\":2}]}" })
	void rejectsInvalidItemsRequest(String body) throws Exception {
		closeAndStart();

		patchItems(kimId, body.formatted(leeCoffee)).andExpectAll(error(400, "INVALID_INPUT"));
		assertThat(actual(leeCoffee)).isNull();
	}

	// 모집의 품목은 30개를 넘을 수 없으므로(R3) 31개 요청은 400이다.
	@Test
	void rejectsMoreThanThirtyItems() throws Exception {
		closeAndStart();
		String lines = IntStream.range(0, 31).mapToObj(i -> line(leeCoffee + 1000 + i, 0, null))
				.collect(Collectors.joining(","));

		patchItems(kimId, "{\"items\":[" + lines + "]}").andExpectAll(error(400, "INVALID_INPUT"));
	}

	// Task 6-3: U+2028·U+2029 줄 구분자도 줄바꿈이다(G7). 앞뒤에 있으면 strip()이 지우므로 공백 제거 전에 거부한다.
	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "줄\\n바꿈", "탭\\t문자", "줄\u2028구분", "문단\u2029구분", "\u2028앞", "뒤\u2029" })
	void rejectsInvalidShortageReason(String reason) throws Exception {
		closeAndStart();

		patchItems(kimId, "{\"items\":[{\"orderItemId\":%d,\"actualQuantity\":0,\"shortageReason\":\"%s\"}]}"
				.formatted(leeCoffee, reason)).andExpectAll(error(400, "INVALID_SHORTAGE_REASON"));
	}

	@Test
	void limitsShortageReasonToHundredCharacters() throws Exception {
		closeAndStart();

		patchItems(kimId, items(line(leeCoffee, 0, "가".repeat(101)))).andExpectAll(error(400, "INVALID_SHORTAGE_REASON"));
		patchItems(kimId, items(line(leeCoffee, 0, "가".repeat(100)))).andExpect(status().isOk());
		assertThat(reason(leeCoffee)).hasSize(100);
	}

	// 한 줄이라도 거부되면 요청 전체가 반영되지 않는다.
	@Test
	void keepsPreviousResultsWhenAnyLineFails() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 1, "품절"))).andExpect(status().isOk());

		patchItems(kimId, items(line(leeCoffee, 2, null), line(parkCroffle, 3, null)))
				.andExpectAll(error(400, "INVALID_ACTUAL_QUANTITY"));

		assertThat(actual(leeCoffee)).isEqualTo(1);
		assertThat(reason(leeCoffee)).isEqualTo("품절");
		assertThat(actual(parkCroffle)).isNull();
	}

	@Test
	void rejectsPurchaseWritesUnlessPurchasing() throws Exception {
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		recruitmentService.close(kimId, recruitmentId);
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		applyAll(kimId, "{\"overwrite\":true}").andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));

		start(kimId).andExpect(status().isOk());
		cancel(kimId, "{\"reason\":\"사유\",\"confirmNoPurchase\":true}").andExpect(status().isOk());
		patchItems(kimId, items(line(leeCoffee, 0, null))).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		applyAll(kimId, "{\"overwrite\":true}").andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		assertThat(actual(leeCoffee)).isNull();
	}

	// ── 요청 금액 상태 (G3, G4, 보완 1). 금액 입력 API는 6-2b이므로 DB에 직접 넣는다. ──

	@Test
	void marksAmountRecheckWhenQuantityChanges() throws Exception {
		closeAndStart();
		applyAll(kimId, "{\"overwrite\":false}").andExpect(status().isOk());
		setAmount(leeId, 6000);

		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].amountRecheckRequired").value(false));
		patchItems(kimId, items(line(leeCoffee, 1, "품절"))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(6000),
				jsonPath("$.participants[0].amountRecheckRequired").value(true));

		assertThat(amountRow(leeId)).containsEntry("requested_amount", 6000)
				.containsEntry("amount_recheck_required", true);
		assertThat(amountRow(parkId)).containsEntry("amount_recheck_required", false);
	}

	// 보완 1: 전량 미구매가 되면 금액과 재확인을 초기화하고 자동 0원으로 응답한다. 다시 구매가 생기면 재입력이 필요하다.
	@Test
	void appliesAutoZeroAndRequiresNewAmountAfterPurchaseReturns() throws Exception {
		closeAndStart();
		applyAll(kimId, "{\"overwrite\":false}").andExpect(status().isOk());
		setAmount(leeId, 6000);
		patchItems(kimId, items(line(leeCoffee, 1, "품절"))).andExpect(status().isOk());

		patchItems(kimId, items(line(leeCoffee, 0, "품절"), line(leeCroffle, 0, "품절"))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(0),
				jsonPath("$.participants[0].autoZeroAmount").value(true),
				jsonPath("$.participants[0].amountRecheckRequired").value(false));
		assertThat(amountRow(leeId)).containsEntry("requested_amount", null)
				.containsEntry("amount_recheck_required", false);

		patchItems(kimId, items(line(leeCroffle, 1, null))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(nullValue()),
				jsonPath("$.participants[0].autoZeroAmount").value(false),
				jsonPath("$.participants[0].amountRecheckRequired").value(false),
				jsonPath("$.blockers", contains("REQUESTED_AMOUNT_MISSING")));
	}

	// Task 6-3: 한 요청의 품목 변경을 모두 적용한 뒤 참여자별 최종 수량으로 금액 상태를 한 번 판단한다.
	// 도중에 잠깐 전량 미구매가 되는 순서(아메리카노 먼저)여도 금액을 지우지 않고 재확인을 표시한다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void judgesAmountByFinalQuantitiesRegardlessOfItemOrder(boolean coffeeFirst) throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 2, null), line(leeCroffle, 0, "품절"))).andExpect(status().isOk());
		setAmount(leeId, 6000);
		String coffee = line(leeCoffee, 0, "품절");
		String croffle = line(leeCroffle, 1, null);

		patchItems(kimId, coffeeFirst ? items(coffee, croffle) : items(croffle, coffee)).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(6000),
				jsonPath("$.participants[0].autoZeroAmount").value(false),
				jsonPath("$.participants[0].amountRecheckRequired").value(true));

		assertThat(amountRow(leeId)).containsEntry("requested_amount", 6000)
				.containsEntry("amount_recheck_required", true);
		assertThat(actual(leeCoffee)).isZero();
		assertThat(actual(leeCroffle)).isEqualTo(1);
	}

	// 최종적으로 전량 미구매이면 순서와 관계없이 금액과 재확인 표시를 초기화한다(보완 1).
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void resetsAmountWhenFinallyFullyUnpurchasedRegardlessOfItemOrder(boolean coffeeFirst) throws Exception {
		closeAndStart();
		applyAll(kimId, "{\"overwrite\":false}").andExpect(status().isOk());
		setAmount(leeId, 6000);
		String coffee = line(leeCoffee, 0, "품절");
		String croffle = line(leeCroffle, 0, "품절");

		patchItems(kimId, coffeeFirst ? items(coffee, croffle) : items(croffle, coffee)).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(0),
				jsonPath("$.participants[0].autoZeroAmount").value(true));

		assertThat(amountRow(leeId)).containsEntry("requested_amount", null)
				.containsEntry("amount_recheck_required", false);
	}

	// PAY-10: 담당자 본인은 금액이 없고 자동 0원 대상도 아니다.
	@Test
	void neverAssignsAmountToHost() throws Exception {
		closeAndStart();

		patchItems(kimId, items(line(kimCroffle, 0, "품절"))).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[2].host").value(true),
				jsonPath("$.participants[2].requestedAmount").value(nullValue()),
				jsonPath("$.participants[2].autoZeroAmount").value(false));
		assertThat(amountRow(kimId)).containsEntry("requested_amount", null);
	}

	// ── 정상 구매 일괄 반영 (G6) ──

	@Test
	void appliesNormalPurchaseWithoutConfirming() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 2, null))).andExpect(status().isOk());

		applyAll(kimId, "{\"overwrite\":false}").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.totalActualQuantity").value(6),
				jsonPath("$.participants[*].items[*].result", everyItem(is("PURCHASED"))));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_item WHERE actual_quantity = quantity",
				Integer.class)).isEqualTo(4);
		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING").containsEntry("confirmed_at", null);
	}

	@Test
	void requiresOverwriteToReplaceExceptionResults() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 1, "품절"), line(parkCroffle, 0, "품절"))).andExpect(status().isOk());
		setAmount(leeId, 4500);

		applyAll(kimId, "{\"overwrite\":false}").andExpectAll(error(409, "PURCHASE_EXCEPTIONS_EXIST"));
		assertThat(actual(leeCoffee)).isEqualTo(1);
		assertThat(actual(leeCroffle)).isNull();
		assertThat(amountRow(leeId)).containsEntry("amount_recheck_required", false);

		applyAll(kimId, "{\"overwrite\":true}").andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].items[0].result").value("PURCHASED"),
				jsonPath("$.participants[0].items[0].shortageReason").value(nullValue()),
				jsonPath("$.participants[0].amountRecheckRequired").value(true),
				jsonPath("$.participants[1].items[0].result").value("PURCHASED"));
		assertThat(reason(leeCoffee)).isNull();
		assertThat(reason(parkCroffle)).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "{}", "{\"overwrite\":null}", "{\"overwrite\":\"true\"}", "{\"overwrite\":1}",
			"{\"overwrite\":0}" })
	void rejectsInvalidApplyAllRequest(String body) throws Exception {
		closeAndStart();

		applyAll(kimId, body).andExpectAll(error(400, "INVALID_INPUT"));
		assertThat(actual(leeCoffee)).isNull();
	}

	// ── PURCHASING 취소 (G8) ──

	@Test
	void cancelsPurchasingWithoutRecordedPurchase() throws Exception {
		closeAndStart();

		cancel(kimId, "{\"reason\":\"카페 휴무\",\"confirmNoPurchase\":true}").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("CANCELLED"),
				jsonPath("$.cancelReason").value("카페 휴무"),
				jsonPath("$.purchaseStartedAt").value("2026-12-01T05:00:00Z"));

		assertThat(recruitmentRow()).containsEntry("status", "CANCELLED");
		assertThat(jdbcTemplate.queryForObject("SELECT purchase_started_at IS NOT NULL FROM recruitment WHERE id = ?",
				Boolean.class, recruitmentId)).isTrue();
	}

	// 전부 0으로 기록해도 실제 구매가 없으므로 취소할 수 있다. 기록은 지우지 않는다.
	@Test
	void cancelsPurchasingWhenAllRecordedZero() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 0, "품절"), line(leeCroffle, 0, "품절"), line(parkCroffle, 0, "품절"),
				line(kimCroffle, 0, "품절"))).andExpect(status().isOk());

		cancel(kimId, "{\"reason\":\"전부 품절\",\"confirmNoPurchase\":true}").andExpect(status().isOk());

		assertThat(actual(leeCoffee)).isZero();
		assertThat(reason(parkCroffle)).isEqualTo("품절");
	}

	// 기록된 구매가 있으면 확인 여부와 관계없이 취소할 수 없다. 정정하면 다시 취소할 수 있다(BP-07).
	@Test
	void rejectsCancelWhenPurchaseRecorded() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(kimCroffle, 1, null))).andExpect(status().isOk());

		cancel(kimId, "{\"reason\":\"사유\",\"confirmNoPurchase\":true}").andExpectAll(error(409, "PURCHASE_RECORDED"));
		cancel(kimId, "{\"reason\":\"사유\"}").andExpectAll(error(409, "PURCHASE_RECORDED"));
		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING");

		patchItems(kimId, items(line(kimCroffle, 0, "착오 정정"))).andExpect(status().isOk());
		cancel(kimId, "{\"reason\":\"사유\",\"confirmNoPurchase\":true}").andExpect(status().isOk());
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"reason\":\"사유\"}", "{\"reason\":\"사유\",\"confirmNoPurchase\":false}",
			"{\"reason\":\"사유\",\"confirmNoPurchase\":null}" })
	void requiresNoPurchaseConfirmation(String body) throws Exception {
		closeAndStart();

		cancel(kimId, body).andExpectAll(error(409, "NO_PURCHASE_NOT_CONFIRMED"));
		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING");
	}

	@ParameterizedTest
	@ValueSource(strings = { "{\"reason\":\"사유\",\"confirmNoPurchase\":\"true\"}",
			"{\"reason\":\"사유\",\"confirmNoPurchase\":1}" })
	void rejectsNonBooleanConfirmation(String body) throws Exception {
		closeAndStart();

		cancel(kimId, body).andExpectAll(error(400, "INVALID_INPUT"));
	}

	// 사유 형식(400)은 잠금 전에 검사한다.
	@Test
	void validatesCancelReasonBeforePurchaseConditions() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(kimCroffle, 1, null))).andExpect(status().isOk());

		cancel(kimId, "{\"reason\":\" \",\"confirmNoPurchase\":true}").andExpectAll(error(400, "INVALID_CANCEL_REASON"));
	}

	// OPEN·CLOSED의 취소는 확인 플래그 없이 그대로 동작한다.
	@ParameterizedTest
	@ValueSource(strings = { "{\"reason\":\"사유\"}", "{\"reason\":\"사유\",\"confirmNoPurchase\":false}" })
	void keepsCancelBeforePurchaseUnchanged(String body) throws Exception {
		cancel(kimId, body).andExpectAll(status().isOk(), jsonPath("$.purchaseStartedAt").value(nullValue()));
	}

	// ── 담당자 구매 시트 (G10) ──

	@Test
	void showsPurchaseSheetToHost() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 1, "품절"))).andExpect(status().isOk());

		String body = sheet(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.recruitmentId").value(recruitmentId),
				jsonPath("$.status").value("PURCHASING"),
				jsonPath("$.totalQuantity").value(6),
				jsonPath("$.totalActualQuantity").value(1),
				jsonPath("$.participants.length()").value(3),
				jsonPath("$.participants[0].nickname").value("lee"),
				jsonPath("$.participants[0].host").value(false),
				jsonPath("$.participants[0].items[0].menuName").value("아메리카노"),
				jsonPath("$.participants[0].items[0].options[0].optionName").value("HOT"),
				jsonPath("$.participants[0].items[0].unitPrice").value(1500),
				jsonPath("$.participants[0].items[1].menuName").value("크로플"),
				jsonPath("$.participants[0].referenceAmount").value(1500),
				jsonPath("$.participants[0].requestedAmount").value(nullValue()),
				jsonPath("$.participants[0].autoZeroAmount").value(false),
				jsonPath("$.participants[1].nickname").value("park"),
				jsonPath("$.participants[1].referenceAmount").value(0),
				jsonPath("$.participants[2].nickname").value("kim"),
				jsonPath("$.participants[2].host").value(true),
				jsonPath("$.blockers", contains("ACTUAL_QUANTITY_UNCONFIRMED", "REQUESTED_AMOUNT_MISSING")))
				.andReturn().getResponse().getContentAsString();

		long leeParticipation = participationId(leeId);
		assertThat(body).contains("\"participationId\":" + leeParticipation).doesNotContain("memberId")
				.doesNotContain("@example.com");
	}

	// 8장의 확정 조건을 고정 순서로 나열한다. 미확인 품목이 있으면 전량 미구매로 안내하지 않는다.
	@Test
	void listsRemainingConfirmationConditionsInOrder() throws Exception {
		closeAndStart();
		patchItems(kimId, items(line(leeCoffee, 0, null), line(leeCroffle, 0, null), line(parkCroffle, 0, null)))
				.andExpectAll(jsonPath("$.blockers", contains("ACTUAL_QUANTITY_UNCONFIRMED", "SHORTAGE_REASON_MISSING")));

		patchItems(kimId, items(line(kimCroffle, 0, null))).andExpectAll(
				jsonPath("$.totalActualQuantity").value(0),
				jsonPath("$.blockers", contains("SHORTAGE_REASON_MISSING", "NOTHING_PURCHASED")));

		applyAll(kimId, "{\"overwrite\":true}").andExpectAll(jsonPath("$.blockers", contains("REQUESTED_AMOUNT_MISSING")));
		setAmount(leeId, 6000);
		setAmount(parkId, 6000);
		sheet(kimId).andExpectAll(jsonPath("$.blockers", empty()));

		patchItems(kimId, items(line(parkCroffle, 1, "품절"))).andExpectAll(
				jsonPath("$.blockers", contains("AMOUNT_RECHECK_REQUIRED")));
	}

	@Test
	void limitsPurchaseSheetToHostAfterPurchaseStarts() throws Exception {
		sheet(kimId).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		recruitmentService.close(kimId, recruitmentId);
		sheet(kimId).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		start(kimId).andExpect(status().isOk());

		sheet(leeId).andExpectAll(error(403, "ACCESS_DENIED"));
		sheet(choiId).andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(get(base(recruitmentId))).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get(base(recruitmentId + 1000)).with(as(kimId)))
				.andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		sheet(kimId).andExpect(status().isOk());

		cancel(kimId, "{\"reason\":\"사유\",\"confirmNoPurchase\":true}").andExpect(status().isOk());
		sheet(kimId).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
	}

	// 확정·완료 이후에도 볼 수 있다. 확정과 완료 API는 6-2b이므로 DB 상태를 직접 바꾼다.
	@ParameterizedTest
	@ValueSource(strings = { "PURCHASE_CONFIRMED", "COMPLETED" })
	void showsPurchaseSheetAfterConfirmation(String status) throws Exception {
		closeAndStart();
		jdbcTemplate.update("UPDATE recruitment SET status = ?, confirmed_at = purchase_started_at, completed_at = "
				+ "IF(? = 'COMPLETED', purchase_started_at, NULL) WHERE id = ?", status, status, recruitmentId);

		sheet(kimId).andExpectAll(status().isOk(), jsonPath("$.status").value(status), jsonPath("$.blockers", empty()));
	}

	// 참여자 수와 관계없이 모집, 참여·회원·품목, 옵션 배치의 3개다.
	@Test
	void readsPurchaseSheetWithFixedQueries() throws Exception {
		closeAndStart();

		SqlCapture.clear();
		sheet(kimId).andExpect(status().isOk());

		assertThat(SqlCapture.statements()).hasSize(3);
	}

	// ── helpers ──

	private void closeAndStart() throws Exception {
		recruitmentService.close(kimId, recruitmentId);
		start(kimId).andExpect(status().isOk());
	}

	private ResultActions start(long memberId) throws Exception {
		return start(recruitmentId, memberId);
	}

	private ResultActions start(long id, long memberId) throws Exception {
		return mockMvc.perform(post(base(id) + "/start").with(as(memberId)).with(csrf()));
	}

	private ResultActions patchItems(long memberId, String body) throws Exception {
		return mockMvc.perform(patch(base(recruitmentId) + "/items").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions applyAll(long memberId, String body) throws Exception {
		return mockMvc.perform(post(base(recruitmentId) + "/apply-all").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions sheet(long memberId) throws Exception {
		return mockMvc.perform(get(base(recruitmentId)).with(as(memberId)));
	}

	private ResultActions cancel(long memberId, String body) throws Exception {
		return mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/cancel").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private void putOrder(long id, long memberId, String body) throws Exception {
		mockMvc.perform(put("/api/recruitments/" + id + "/participations/me").with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isOk())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
	}

	private static String items(String... lines) {
		return "{\"items\":[" + String.join(",", lines) + "]}";
	}

	private static String line(long orderItemId, int actualQuantity, String reason) {
		String reasonJson = reason == null ? "null" : "\"" + reason + "\"";
		return "{\"orderItemId\":%d,\"actualQuantity\":%d,\"shortageReason\":%s}".formatted(orderItemId, actualQuantity,
				reasonJson);
	}

	private static String base(long id) {
		return "/api/recruitments/" + id + "/purchase";
	}

	private long itemId(long memberId, long menuId) {
		return jdbcTemplate.queryForObject("SELECT i.id FROM order_item i JOIN participation p ON p.id = i.participation_id "
				+ "WHERE p.recruitment_id = ? AND p.member_id = ? AND i.menu_id = ?", Long.class, recruitmentId, memberId,
				menuId);
	}

	private long participationId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private Integer actual(long itemId) {
		return jdbcTemplate.queryForObject("SELECT actual_quantity FROM order_item WHERE id = ?", Integer.class, itemId);
	}

	private String reason(long itemId) {
		return jdbcTemplate.queryForObject("SELECT shortage_reason FROM order_item WHERE id = ?", String.class, itemId);
	}

	private void setAmount(long memberId, int amount) {
		jdbcTemplate.update("UPDATE participation SET requested_amount = ? WHERE recruitment_id = ? AND member_id = ?",
				amount, recruitmentId, memberId);
	}

	private Map<String, Object> amountRow(long memberId) {
		return jdbcTemplate.queryForMap("SELECT requested_amount, amount_recheck_required FROM participation "
				+ "WHERE recruitment_id = ? AND member_id = ?", recruitmentId, memberId);
	}

	private Map<String, Object> recruitmentRow() {
		return jdbcTemplate.queryForMap("SELECT status, ordered_quantity, confirmed_at FROM recruitment WHERE id = ?",
				recruitmentId);
	}

	private static void assertLockedFirst() {
		List<String> statements = SqlCapture.statements();
		assertThat(statements.getFirst()).contains("for update").contains("from recruitment").doesNotContain("join");
	}

	private static RecruitmentRequest recruitment(int max) {
		return new RecruitmentRequest("제목", OrderTestData.CAFE, "장소", DEADLINE, DEADLINE.plusMinutes(30), max);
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
