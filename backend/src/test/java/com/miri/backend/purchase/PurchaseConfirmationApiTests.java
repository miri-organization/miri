package com.miri.backend.purchase;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.empty;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.CafeMenuFixture;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 요청 금액 저장, 구매 확정, 픽업 완료, 확정 이후 불변성과 참여자 공개(구매 정책 6.2, 8장).
 *
 * <pre>
 * 담당자 kim: 크로플 1
 * lee: 아메리카노(HOT) 2 [1500], 크로플 1 [3000]
 * park: 크로플 2 [3000]
 * </pre>
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PurchaseConfirmationApiTests {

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

	private long leeParticipation;

	private long parkParticipation;

	private long kimParticipation;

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
		putOrder(recruitmentId, leeId, order(item(100, 2, 5000), item(101, 1))).andExpect(status().isOk());
		putOrder(recruitmentId, parkId, order(item(101, 2))).andExpect(status().isOk());
		putOrder(recruitmentId, kimId, order(item(101, 1))).andExpect(status().isOk());
		leeCoffee = itemId(leeId, 100);
		leeCroffle = itemId(leeId, 101);
		parkCroffle = itemId(parkId, 101);
		kimCroffle = itemId(kimId, 101);
		leeParticipation = participationId(leeId);
		parkParticipation = participationId(parkId);
		kimParticipation = participationId(kimId);
		recruitmentService.close(kimId, recruitmentId);
		action(kimId, "/purchase/start").andExpect(status().isOk());
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// ── 요청 금액 (6.2) ──

	// 요청 금액은 실제 수량 × 스냅샷 가격으로 자동 계산된다. 직접 고친 금액만 저장하고, 수량이 바뀌면 그 금액만 재확인한다.
	@Test
	void savesAmountsAndClearsRecheck() throws Exception {
		applyAll().andExpectAll(
				jsonPath("$.participants[0].requestedAmount").value(6000),
				jsonPath("$.participants[0].amountManual").value(false),
				jsonPath("$.participants[1].requestedAmount").value(6000),
				jsonPath("$.blockers", empty()));

		// lee는 할인 금액으로 고치고, park는 자동 계산 금액과 같은 값이라 자동으로 남는다.
		amounts(kimId, amount(leeParticipation, 5500), amount(parkParticipation, 6000)).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(5500),
				jsonPath("$.participants[0].amountManual").value(true),
				jsonPath("$.participants[1].requestedAmount").value(6000),
				jsonPath("$.participants[1].amountManual").value(false),
				jsonPath("$.blockers", empty()));
		items(kimId, line(leeCoffee, 1, "품절"), line(parkCroffle, 1, "품절")).andExpectAll(
				jsonPath("$.participants[0].requestedAmount").value(5500),
				jsonPath("$.participants[0].referenceAmount").value(4500),
				jsonPath("$.participants[0].amountRecheckRequired").value(true),
				jsonPath("$.participants[1].requestedAmount").value(3000),
				jsonPath("$.participants[1].amountRecheckRequired").value(false));

		amounts(kimId, amount(leeParticipation, 4000)).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(4000),
				jsonPath("$.participants[0].amountRecheckRequired").value(false),
				jsonPath("$.participants[1].requestedAmount").value(3000));

		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 4000)
				.containsEntry("amount_recheck_required", false);
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", null);
	}

	// J2: 같은 금액을 다시 저장해도 다시 확인한 것으로 본다.
	@Test
	void clearsRecheckWhenSameAmountSavedAgain() throws Exception {
		applyAll();
		amounts(kimId, amount(leeParticipation, 5500)).andExpect(status().isOk());
		items(kimId, line(leeCoffee, 1, "품절")).andExpect(jsonPath("$.participants[0].amountRecheckRequired").value(true));

		amounts(kimId, amount(leeParticipation, 5500)).andExpectAll(
				jsonPath("$.participants[0].requestedAmount").value(5500),
				jsonPath("$.participants[0].amountRecheckRequired").value(false));
	}

	// requestedAmount null(또는 생략)은 수동 금액을 지우고 자동 계산 금액으로 되돌린다. 담당자 본인은 대상이 아니다.
	@Test
	void resetsManualAmountToAutoAmount() throws Exception {
		applyAll();
		amounts(kimId, amount(leeParticipation, 5000), amount(parkParticipation, 4000)).andExpect(status().isOk());
		items(kimId, line(leeCoffee, 1, "품절")).andExpect(jsonPath("$.participants[0].amountRecheckRequired").value(true));

		patchJson(kimId, "/purchase/amounts", "{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":null},{\"participationId\":%d}]}"
				.formatted(leeParticipation, parkParticipation)).andExpectAll(
						status().isOk(),
						jsonPath("$.participants[0].requestedAmount").value(4500),
						jsonPath("$.participants[0].amountManual").value(false),
						jsonPath("$.participants[0].amountRecheckRequired").value(false),
						jsonPath("$.participants[1].requestedAmount").value(6000),
						jsonPath("$.participants[1].amountManual").value(false),
						jsonPath("$.blockers", empty()));
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", null)
				.containsEntry("amount_recheck_required", false);
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", null);

		patchJson(kimId, "/purchase/amounts", "{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":null}]}"
				.formatted(kimParticipation)).andExpectAll(error(409, "AMOUNT_NOT_EDITABLE"));
	}

	// 자동 계산 금액(일부라도 구매)과 직접 입력한 0원을 구분한다. 일부라도 구매한 참여자는 0원을 직접 입력할 수 있다.
	@Test
	void distinguishesAutoAmountFromEnteredZero() throws Exception {
		items(kimId, line(leeCoffee, 0, "품절"), line(leeCroffle, 1, null), line(parkCroffle, 2, null))
				.andExpectAll(
						jsonPath("$.participants[0].requestedAmount").value(3000),
						jsonPath("$.participants[0].amountManual").value(false));

		amounts(kimId, amount(leeParticipation, 0)).andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(0),
				jsonPath("$.participants[0].amountManual").value(true),
				jsonPath("$.participants[0].autoZeroAmount").value(false),
				jsonPath("$.participants[1].requestedAmount").value(6000),
				jsonPath("$.participants[1].amountManual").value(false));

		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 0);
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", null);
	}

	// 자동 계산 금액이 요청 금액 상한(1,000,000원)을 넘으면 그대로 저장할 수 없으므로 직접 입력해야 확정할 수 있다.
	@Test
	void requiresManualAmountWhenAutoAmountExceedsLimit() throws Exception {
		jdbcTemplate.update("UPDATE order_item SET unit_price = 600000 WHERE id = ?", parkCroffle);
		applyAll().andExpectAll(
				jsonPath("$.participants[1].referenceAmount").value(1_200_000),
				jsonPath("$.participants[1].requestedAmount").value(nullValue()),
				jsonPath("$.blockers", contains("REQUESTED_AMOUNT_MISSING")));
		assertConfirmBlockedBy("REQUESTED_AMOUNT_MISSING");

		amounts(kimId, amount(parkParticipation, 1_000_000)).andExpectAll(
				jsonPath("$.participants[1].requestedAmount").value(1_000_000),
				jsonPath("$.participants[1].amountManual").value(true),
				jsonPath("$.blockers", empty()));
		action(kimId, "/purchase/confirm").andExpect(status().isOk());
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", 1_000_000);
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 6000);
	}

	// PAY-10: 담당자 본인에게는 금액을 설정하지 않는다.
	@Test
	void rejectsAmountForHost() throws Exception {
		applyAll();

		amounts(kimId, amount(leeParticipation, 4500), amount(kimParticipation, 3000))
				.andExpectAll(error(409, "AMOUNT_NOT_EDITABLE"));

		assertThat(amountRow(kimParticipation)).containsEntry("requested_amount", null);
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", null);
	}

	// PAY-09: 자동 0원 대상은 0원을 포함해 금액을 수정할 수 없다. 구매가 다시 생기면 자동 계산 금액이 적용된다.
	@Test
	void rejectsAmountForAutoZeroAndRequiresNewAmountAfterPurchase() throws Exception {
		items(kimId, line(parkCroffle, 0, "품절")).andExpect(status().isOk());

		amounts(kimId, amount(parkParticipation, 3000)).andExpectAll(error(409, "AMOUNT_NOT_EDITABLE"));
		amounts(kimId, amount(parkParticipation, 0)).andExpectAll(error(409, "AMOUNT_NOT_EDITABLE"));
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", null);

		// 다시 구매가 생기면 자동 계산 금액이 적용된다(입력할 필요가 없다).
		items(kimId, line(parkCroffle, 1, "품절"), line(leeCoffee, 2, null), line(leeCroffle, 1, null), line(kimCroffle, 1, null))
				.andExpectAll(
						jsonPath("$.participants[1].requestedAmount").value(3000),
						jsonPath("$.participants[1].autoZeroAmount").value(false),
						jsonPath("$.participants[1].amountManual").value(false),
						jsonPath("$.blockers", empty()));
		amounts(kimId, amount(parkParticipation, 2500)).andExpectAll(
				jsonPath("$.participants[1].requestedAmount").value(2500),
				jsonPath("$.participants[1].amountManual").value(true));
	}

	@Test
	void acceptsAmountBoundaries() throws Exception {
		applyAll();

		amounts(kimId, amount(leeParticipation, 0), amount(parkParticipation, 1_000_000)).andExpect(status().isOk());
		amounts(kimId, amount(leeParticipation, -1)).andExpectAll(error(400, "INVALID_REQUESTED_AMOUNT"));
		amounts(kimId, amount(leeParticipation, 1_000_001)).andExpectAll(error(400, "INVALID_REQUESTED_AMOUNT"));

		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", 1_000_000);
	}

	@ParameterizedTest
	@ValueSource(strings = {
			"{}",
			"{\"amounts\":[]}",
			"{\"amounts\":[null]}",
			"{\"amounts\":[{\"requestedAmount\":100}]}",
			"{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":1.5}]}",
			"{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":\"100\"}]}",
			"{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":10000000000}]}",
			"{\"amounts\":[{\"participationId\":%1$d,\"requestedAmount\":1},{\"participationId\":%1$d,\"requestedAmount\":2}]}" })
	void rejectsInvalidAmountsRequest(String body) throws Exception {
		applyAll();

		patchJson(kimId, "/purchase/amounts", body.formatted(leeParticipation)).andExpectAll(error(400, "INVALID_INPUT"));
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", null);
	}

	// 다른 모집의 참여는 대상이 아니다. 한 줄이라도 거부되면 아무것도 저장하지 않는다.
	@Test
	void rejectsParticipationOfOtherRecruitment() throws Exception {
		long other = recruitmentService.create(parkId, recruitment(5)).recruitmentId();
		putOrder(other, leeId, order(item(101, 1))).andExpect(status().isOk());
		long otherParticipation = jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ?",
				Long.class, other);
		applyAll();

		amounts(kimId, amount(leeParticipation, 4500), amount(otherParticipation, 100))
				.andExpectAll(error(400, "INVALID_PURCHASE_TARGET"));
		amounts(kimId, amount(otherParticipation + 1000, 100)).andExpectAll(error(400, "INVALID_PURCHASE_TARGET"));

		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", null);
	}

	@Test
	void requiresHostAndPurchasingForAmounts() throws Exception {
		amounts(leeId, amount(leeParticipation, 100)).andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(patch(base() + "/purchase/amounts").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body(amount(leeParticipation, 100)))).andExpectAll(error(401, "UNAUTHENTICATED"));

		long closed = recruitmentService.create(kimId, recruitment(5)).recruitmentId();
		putOrder(closed, leeId, order(item(101, 1))).andExpect(status().isOk());
		recruitmentService.close(kimId, closed);
		mockMvc.perform(patch("/api/recruitments/" + closed + "/purchase/amounts").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body(amount(leeParticipation, 100))))
				.andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
	}

	// ── 구매 확정 (8장) ──

	@Test
	void confirmsPurchaseWhenAllConditionsMet() throws Exception {
		applyAll();
		amounts(kimId, amount(leeParticipation, 6000), amount(parkParticipation, 6000)).andExpect(status().isOk());
		CLOCK.advance(Duration.ofMinutes(10));

		action(kimId, "/purchase/confirm").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("PURCHASE_CONFIRMED"),
				jsonPath("$.blockers", empty()),
				jsonPath("$.nothingToDeliver").value(false));

		assertThat(recruitmentRow()).containsEntry("status", "PURCHASE_CONFIRMED");
		assertThat(sqlTrue("confirmed_at = '2026-12-01 05:10:00' AND purchase_started_at = '2026-12-01 05:00:00'"))
				.isTrue();
		detail().andExpectAll(jsonPath("$.status").value("PURCHASE_CONFIRMED"),
				jsonPath("$.confirmedAt").value("2026-12-01T05:10:00Z"));
	}

	// 확정 실패 코드는 그 시점 구매 시트의 첫 확정 불가 사유와 같다. 실패해도 아무것도 바뀌지 않는다.
	@Test
	void rejectsConfirmationWithFirstBlockerOfSheet() throws Exception {
		assertConfirmBlockedBy("ACTUAL_QUANTITY_UNCONFIRMED");

		items(kimId, line(leeCoffee, 0, null), line(leeCroffle, 0, null), line(parkCroffle, 0, null), line(kimCroffle, 0, null))
				.andExpect(status().isOk());
		assertConfirmBlockedBy("SHORTAGE_REASON_MISSING");

		items(kimId, line(leeCoffee, 0, "품절"), line(leeCroffle, 0, "품절"), line(parkCroffle, 0, "품절"),
				line(kimCroffle, 0, "품절")).andExpect(status().isOk());
		assertConfirmBlockedBy("NOTHING_PURCHASED");

		// 요청 금액은 자동 계산되므로 수량을 모두 확인하면 금액 조건은 충족된다. 직접 고친 금액은 수량이 바뀌면 재확인한다.
		applyAll().andExpect(jsonPath("$.blockers", empty()));
		amounts(kimId, amount(leeParticipation, 5500), amount(parkParticipation, 5000)).andExpect(status().isOk());
		items(kimId, line(parkCroffle, 1, "품절")).andExpect(status().isOk());
		assertConfirmBlockedBy("AMOUNT_RECHECK_REQUIRED");

		amounts(kimId, amount(parkParticipation, 3000)).andExpect(status().isOk());
		sheet(kimId).andExpect(jsonPath("$.blockers", empty()));
		action(kimId, "/purchase/confirm").andExpect(status().isOk());
	}

	// 확정 시 적용 금액을 저장한다: 자동 계산 금액, 자동 0원은 0(G3). 담당자 금액은 NULL 그대로다.
	@Test
	void storesAutoZeroOnConfirmation() throws Exception {
		items(kimId, line(leeCoffee, 2, null), line(leeCroffle, 1, null), line(parkCroffle, 0, "품절"),
				line(kimCroffle, 1, null)).andExpect(status().isOk());
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", null);

		action(kimId, "/purchase/confirm").andExpectAll(
				status().isOk(),
				jsonPath("$.participants[0].requestedAmount").value(6000),
				jsonPath("$.participants[0].amountManual").value(false),
				jsonPath("$.participants[1].requestedAmount").value(0),
				jsonPath("$.participants[1].autoZeroAmount").value(true));

		// 수동 금액이 없던 lee는 자동 계산 금액을, 전량 미구매 park는 0을 확정 금액으로 저장한다.
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 6000);
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", 0);
		assertThat(amountRow(kimParticipation)).containsEntry("requested_amount", null);
		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 6000);
	}

	// 보완 2, BP-16: 담당자 음료만 구매해도 확정을 거쳐 같은 완료 API로 종료한다. "전달할 음료 없음"은 계산한다.
	@Test
	void completesWithNothingToDeliverWhenOnlyHostDrinkPurchased() throws Exception {
		items(kimId, line(leeCoffee, 0, "품절"), line(leeCroffle, 0, "품절"), line(parkCroffle, 0, "품절"),
				line(kimCroffle, 1, null)).andExpect(status().isOk());
		sheet(kimId).andExpectAll(jsonPath("$.blockers", empty()), jsonPath("$.nothingToDeliver").value(false));

		action(kimId, "/purchase/confirm").andExpectAll(status().isOk(), jsonPath("$.nothingToDeliver").value(true));
		CLOCK.advance(Duration.ofMinutes(20));
		action(kimId, "/complete").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("COMPLETED"),
				jsonPath("$.nothingToDeliver").value(true));

		assertThat(amountRow(leeParticipation)).containsEntry("requested_amount", 0);
		assertThat(amountRow(parkParticipation)).containsEntry("requested_amount", 0);
		assertThat(sqlTrue("completed_at = '2026-12-01 05:20:00' AND completed_at >= confirmed_at")).isTrue();
	}

	@Test
	void completesPickupAfterConfirmation() throws Exception {
		confirmNormally();
		CLOCK.advance(Duration.ofMinutes(30));

		action(kimId, "/complete").andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("COMPLETED"),
				jsonPath("$.nothingToDeliver").value(false));

		detail().andExpectAll(jsonPath("$.status").value("COMPLETED"),
				jsonPath("$.completedAt").value("2026-12-01T05:30:00Z"));
	}

	@Test
	void rejectsConfirmAndCompleteInWrongStates() throws Exception {
		action(kimId, "/complete").andExpectAll(error(409, "PURCHASE_NOT_CONFIRMED"));
		action(leeId, "/purchase/confirm").andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(post(base() + "/purchase/confirm").with(csrf())).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(post("/api/recruitments/" + (recruitmentId + 1000) + "/purchase/confirm").with(asActor(kimId))
				.with(csrf())).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));

		confirmNormally();
		action(kimId, "/purchase/confirm").andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		action(parkId, "/complete").andExpectAll(error(403, "ACCESS_DENIED"));
		action(kimId, "/complete").andExpect(status().isOk());
		action(kimId, "/complete").andExpectAll(error(409, "PURCHASE_NOT_CONFIRMED"));
		action(kimId, "/purchase/confirm").andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));

		long closed = recruitmentService.create(kimId, recruitment(5)).recruitmentId();
		recruitmentService.close(kimId, closed);
		mockMvc.perform(post("/api/recruitments/" + closed + "/purchase/confirm").with(asActor(kimId)).with(csrf()))
				.andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		mockMvc.perform(post("/api/recruitments/" + closed + "/complete").with(asActor(kimId)).with(csrf()))
				.andExpectAll(error(409, "PURCHASE_NOT_CONFIRMED"));
	}

	// PUR-10, PAY-05: 확정 후에는 주문, 실제 수량, 사유, 금액을 바꿀 수 없다. 완료 후에도 같다.
	@ParameterizedTest
	@ValueSource(booleans = { false, true })
	void forbidsChangesAfterConfirmation(boolean completed) throws Exception {
		confirmNormally();
		if (completed) {
			action(kimId, "/complete").andExpect(status().isOk());
		}
		List<Map<String, Object>> items = jdbcTemplate.queryForList("SELECT * FROM order_item ORDER BY id");
		List<Map<String, Object>> participations = jdbcTemplate.queryForList("SELECT * FROM participation ORDER BY id");

		items(kimId, line(leeCoffee, 1, "품절")).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		mockMvc.perform(post(base() + "/purchase/apply-all").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"overwrite\":true}"))
				.andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		amounts(kimId, amount(leeParticipation, 1)).andExpectAll(error(409, "PURCHASE_NOT_IN_PROGRESS"));
		mockMvc.perform(post(base() + "/cancel").with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"사유\",\"confirmNoPurchase\":true}"))
				.andExpectAll(error(409, "RECRUITMENT_CANNOT_BE_CANCELLED"));
		putOrder(recruitmentId, leeId, order(item(101, 1))).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
		mockMvc.perform(delete(base() + "/participations/me").with(asActor(leeId)).with(csrf()))
				.andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));

		assertThat(jdbcTemplate.queryForList("SELECT * FROM order_item ORDER BY id")).isEqualTo(items);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM participation ORDER BY id")).isEqualTo(participations);
	}

	// 참고 금액은 long으로 계산한다. 한 잔 가격이 INT 최댓값이고 2잔이면 INT 범위를 넘는다.
	@Test
	void calculatesReferenceAmountWithoutOverflow() throws Exception {
		new CafeMenuFixture(jdbcTemplate).menu(104, 10, "비싼 메뉴", Integer.MAX_VALUE, 4, true);
		long big = recruitmentService.create(kimId, recruitment(10)).recruitmentId();
		putOrder(big, leeId, order(item(104, 2))).andExpect(status().isOk());
		putOrder(big, parkId, order(item(104, 2))).andExpect(status().isOk());
		recruitmentService.close(kimId, big);
		mockMvc.perform(post("/api/recruitments/" + big + "/purchase/start").with(asActor(kimId)).with(csrf()))
				.andExpect(status().isOk());

		mockMvc.perform(post("/api/recruitments/" + big + "/purchase/apply-all").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"overwrite\":false}")).andExpectAll(
						status().isOk(),
						jsonPath("$.participants[0].referenceAmount").value(2L * Integer.MAX_VALUE),
						jsonPath("$.participants[1].referenceAmount").value(2L * Integer.MAX_VALUE));
	}

	// ── 참여자 공개 (8.3) ──

	@Test
	void disclosesOwnPurchaseResultOnlyAfterConfirmation() throws Exception {
		items(kimId, line(leeCoffee, 1, "HOT 1잔만 가능"), line(leeCroffle, 1, null), line(parkCroffle, 2, null),
				line(kimCroffle, 1, null)).andExpect(status().isOk());
		amounts(kimId, amount(leeParticipation, 4500), amount(parkParticipation, 6000)).andExpect(status().isOk());
		myOrder(leeId).andExpectAll(status().isOk(), jsonPath("$", hasKey("purchase")),
				jsonPath("$.purchase").value(nullValue()));

		action(kimId, "/purchase/confirm").andExpect(status().isOk());

		String body = myOrder(leeId).andExpectAll(
				status().isOk(),
				jsonPath("$.items.length()").value(2),
				jsonPath("$.purchase.items.length()").value(2),
				jsonPath("$.purchase.items[0].orderItemId").value(leeCoffee),
				jsonPath("$.purchase.items[0].length()").value(4),
				// Task 8-5b: 참여자는 확정 후 분석 활용 여부(OCR-14)를 함께 본다. 영수증이 없으면 NO_RECEIPT다.
				jsonPath("$.purchase.length()").value(4),
				jsonPath("$.purchase.analysisUsage").value("NO_RECEIPT"),
				jsonPath("$.purchase.items[0].actualQuantity").value(1),
				jsonPath("$.purchase.items[0].shortageReason").value("HOT 1잔만 가능"),
				jsonPath("$.purchase.items[0].result").value("PARTIAL"),
				jsonPath("$.purchase.items[1].result").value("PURCHASED"),
				jsonPath("$.purchase.totalActualQuantity").value(2),
				jsonPath("$.purchase.requestedAmount").value(4500))
				.andReturn().getResponse().getContentAsString();
		assertThat(body).doesNotContain("park").doesNotContain("@example.com")
				.doesNotContain("memberId");
		myOrder(parkId).andExpect(jsonPath("$.purchase.requestedAmount").value(6000));

		action(kimId, "/complete").andExpect(status().isOk());
		myOrder(leeId).andExpect(jsonPath("$.purchase.requestedAmount").value(4500));
	}

	// 담당자 본인 주문도 확정 후에 결과가 보이지만 금액은 없다. 구매 시트는 참여자에게 열리지 않는다.
	@Test
	void showsHostOwnResultWithoutAmount() throws Exception {
		confirmNormally();

		myOrder(kimId).andExpectAll(
				status().isOk(),
				jsonPath("$.purchase", hasKey("requestedAmount")),
				jsonPath("$.purchase.items[0].result").value("PURCHASED"),
				jsonPath("$.purchase.requestedAmount").value(nullValue()));
		sheet(leeId).andExpectAll(error(403, "ACCESS_DENIED"));
		sheet(choiId).andExpectAll(error(403, "ACCESS_DENIED"));
	}

	// PURCHASING에서 취소된 모집은 확정되지 않았으므로 결과를 공개하지 않는다.
	@Test
	void hidesPurchaseResultOfCancelledRecruitment() throws Exception {
		items(kimId, line(leeCoffee, 0, "품절")).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/cancel").with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"reason\":\"휴무\",\"confirmNoPurchase\":true}")).andExpect(status().isOk());

		myOrder(leeId).andExpectAll(status().isOk(), jsonPath("$", hasKey("purchase")),
				jsonPath("$.purchase").value(nullValue()));
	}

	// ── helpers ──

	private void confirmNormally() throws Exception {
		applyAll();
		amounts(kimId, amount(leeParticipation, 6000), amount(parkParticipation, 6000)).andExpect(status().isOk());
		action(kimId, "/purchase/confirm").andExpect(status().isOk());
	}

	private void assertConfirmBlockedBy(String code) throws Exception {
		String sheet = sheet(kimId).andReturn().getResponse().getContentAsString();
		assertThat((String) JsonPath.read(sheet, "$.blockers[0]")).isEqualTo(code);
		List<Map<String, Object>> before = jdbcTemplate.queryForList("SELECT * FROM participation ORDER BY id");

		action(kimId, "/purchase/confirm").andExpectAll(error(409, code));

		assertThat(recruitmentRow()).containsEntry("status", "PURCHASING").containsEntry("confirmed_at", null);
		assertThat(jdbcTemplate.queryForList("SELECT * FROM participation ORDER BY id")).isEqualTo(before);
	}

	private ResultActions applyAll() throws Exception {
		return mockMvc.perform(post(base() + "/purchase/apply-all").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"overwrite\":true}")).andExpect(status().isOk());
	}

	private ResultActions action(long memberId, String path) throws Exception {
		return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(base() + path)
				.with(asActor(memberId)).with(csrf()));
	}

	private ResultActions items(long memberId, String... lines) throws Exception {
		return patchJson(memberId, "/purchase/items", "{\"items\":[" + String.join(",", lines) + "]}");
	}

	private ResultActions amounts(long memberId, String... amounts) throws Exception {
		return patchJson(memberId, "/purchase/amounts", body(amounts));
	}

	private ResultActions patchJson(long memberId, String path, String body) throws Exception {
		return mockMvc.perform(patch(base() + path).with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions sheet(long memberId) throws Exception {
		return mockMvc.perform(get(base() + "/purchase").with(asActor(memberId)));
	}

	private ResultActions myOrder(long memberId) throws Exception {
		return mockMvc.perform(get(base() + "/participations/me").with(asActor(memberId)));
	}

	private ResultActions detail() throws Exception {
		return mockMvc.perform(get(base()).with(expectActor("guest")));
	}

	private ResultActions putOrder(long id, long memberId, String body) throws Exception {
		return mockMvc.perform(put("/api/recruitments/" + id + "/participations/me").with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static String body(String... amounts) {
		return "{\"amounts\":[" + String.join(",", amounts) + "]}";
	}

	private static String amount(long participationId, int requestedAmount) {
		return "{\"participationId\":%d,\"requestedAmount\":%d}".formatted(participationId, requestedAmount);
	}

	private static String line(long orderItemId, int actualQuantity, String reason) {
		String reasonJson = reason == null ? "null" : "\"" + reason + "\"";
		return "{\"orderItemId\":%d,\"actualQuantity\":%d,\"shortageReason\":%s}".formatted(orderItemId, actualQuantity,
				reasonJson);
	}

	private String base() {
		return "/api/recruitments/" + recruitmentId;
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

	private Map<String, Object> amountRow(long participationId) {
		return jdbcTemplate.queryForMap("SELECT requested_amount, amount_recheck_required FROM participation WHERE id = ?",
				participationId);
	}

	private Map<String, Object> recruitmentRow() {
		return jdbcTemplate.queryForMap("SELECT status, confirmed_at FROM recruitment WHERE id = ?", recruitmentId);
	}

	private boolean sqlTrue(String condition) {
		return jdbcTemplate.queryForObject("SELECT " + condition + " FROM recruitment WHERE id = ?", Boolean.class,
				recruitmentId);
	}

	private static RecruitmentRequest recruitment(int max) {
		return new RecruitmentRequest("제목", OrderTestData.CAFE, "장소", DEADLINE, DEADLINE.plusMinutes(30), max);
	}
	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
