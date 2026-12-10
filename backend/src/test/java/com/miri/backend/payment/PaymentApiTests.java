package com.miri.backend.payment;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;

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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.CafeMenuFixture;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.FakePaymentGateway.Behavior;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;

/**
 * 결제 API(A1·A2·A4·A10)의 HTTP 계약. Fake 결제 공급자를 쓰므로 실제 토스 API를 부르지 않는다.
 *
 * <pre>
 * host 담당자: 크로플 1 / lee: 아메리카노 HOT 2 (3,000원) / park: 크로플 1 (3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PaymentApiTests {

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
	private FakePaymentGateway gateway;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long hostId;

	private long leeId;

	private long parkId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() throws Exception {
		CLOCK.set(NOW);
		gateway.reset();
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		parkId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = createRecruitment();
		order(hostId, OrderTestData.item(101, 1)).andExpect(status().isOk());
		order(leeId, OrderTestData.item(100, 2, 5000)).andExpect(status().isOk());
		order(parkId, OrderTestData.item(101, 1)).andExpect(status().isOk());
	}

	@AfterEach
	void cleanUp() {
		gateway.reset();
		fixture.deleteAll();
	}

	// ── 정상 흐름 ──

	@Test
	void preparesWithServerAmountAndConfirms() throws Exception {
		String orderId = prepare(leeId)
				.andExpectAll(status().isCreated(), jsonPath("$.amount").value(3000),
						jsonPath("$.customerKey").value("ANONYMOUS"), jsonPath("$.provider").value("FAKE"),
						jsonPath("$.testMode").value(true), jsonPath("$.orderName").value("MIRI 결제 모집"),
						header().string("X-Miri-Actor", Long.toString(leeId)))
				.andReturn().getResponse().getContentAsString().transform(body -> JsonPath.read(body, "$.orderId"));

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isOk(), jsonPath("$.state").value("PAID"), jsonPath("$.amount").value(3000),
						jsonPath("$.orderLocked").value(true), jsonPath("$.testMode").value(true),
						jsonPath("$.paymentKey").doesNotExist());

		assertThat(paymentStatus(orderId)).isEqualTo("PAID");
		assertThat(gateway.calls()).singleElement().satisfies(call -> {
			assertThat(call.amount()).isEqualTo(3000);
			assertThat(call.inTransaction()).as("PG 호출은 트랜잭션 밖").isFalse();
			assertThat(call.idempotencyKey().toString()).isEqualTo(idempotencyKey(orderId));
		});
		getMine(leeId).andExpectAll(status().isOk(), jsonPath("$.state").value("PAID"),
				jsonPath("$.orderId").value(orderId));
	}

	// 중복 승인 요청은 PG를 다시 부르지 않고 현재 상태를 돌려준다.
	@Test
	void returnsCurrentStateForDuplicateConfirm() throws Exception {
		String orderId = prepareOrderId(leeId);
		confirm(leeId, orderId, "tgen_lee", 3000).andExpect(status().isOk());

		confirm(leeId, orderId, "tgen_lee", 3000).andExpectAll(status().isOk(), jsonPath("$.state").value("PAID"));

		assertThat(gateway.calls()).hasSize(1);
		prepare(leeId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_ALREADY_COMPLETED"));
	}

	// ── 위변조·소유권·자격 ──

	@Test
	void rejectsTamperedAmountWithoutCallingGateway() throws Exception {
		String orderId = prepareOrderId(leeId);

		confirm(leeId, orderId, "tgen_lee", 100)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_AMOUNT_MISMATCH"));

		assertThat(gateway.calls()).isEmpty();
		assertThat(paymentStatus(orderId)).isEqualTo("READY");
	}

	@Test
	void hidesOtherMembersPayments() throws Exception {
		String orderId = prepareOrderId(leeId);

		confirm(parkId, orderId, "tgen_park", 3000)
				.andExpectAll(status().isNotFound(), jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
		long outsider = fixture.member("out@example.com", "out");
		getMine(outsider).andExpectAll(status().isNotFound(), jsonPath("$.code").value("PARTICIPATION_NOT_FOUND"));
		sync(outsider).andExpectAll(status().isNotFound(), jsonPath("$.code").value("PARTICIPATION_NOT_FOUND"));
		prepare(outsider).andExpectAll(status().isNotFound(), jsonPath("$.code").value("PARTICIPATION_NOT_FOUND"));
		assertThat(gateway.calls()).isEmpty();
	}

	@Test
	void forbidsHostPayment() throws Exception {
		prepare(hostId).andExpectAll(status().isConflict(), jsonPath("$.code").value("HOST_PAYMENT_NOT_ALLOWED"));
		getMine(hostId).andExpectAll(status().isOk(), jsonPath("$.paymentRequired").value(false),
				jsonPath("$.state").value("NOT_REQUIRED"));
	}

	@Test
	void requiresPaymentRequiredRecruitment() throws Exception {
		jdbcTemplate.update("UPDATE recruitment SET payment_required = FALSE WHERE id = ?", recruitmentId);

		prepare(leeId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_NOT_REQUIRED"));
		getMine(leeId).andExpectAll(status().isOk(), jsonPath("$.state").value("NOT_REQUIRED"));
	}

	// D15: 결제 금액은 100~1,000,000원. 테스트 환경 PG가 막지 않으므로 서버가 거부한다(PoC P12).
	@Test
	void rejectsAmountOutOfRange() throws Exception {
		CafeMenuFixture cafes = new CafeMenuFixture(jdbcTemplate);
		cafes.menu(120, 10, "얼음물", 99, 5, true);
		cafes.menu(121, 10, "원두 한 포대", 500_001, 6, true);
		long cheap = fixture.member("cheap@example.com", "cheap");
		long rich = fixture.member("rich@example.com", "rich");
		order(cheap, OrderTestData.item(120, 1)).andExpect(status().isOk());
		order(rich, OrderTestData.item(121, 2)).andExpect(status().isOk());

		prepare(cheap).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_AMOUNT_OUT_OF_RANGE"));
		prepare(rich).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_AMOUNT_OUT_OF_RANGE"));
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payment", Integer.class)).isZero();
	}

	// 결제 준비 후 다른 탭에서 주문을 바꾸면 이전 결제 정보로 승인할 수 없다.
	@Test
	void rejectsConfirmAfterOrderChanged() throws Exception {
		String orderId = prepareOrderId(leeId);
		order(leeId, OrderTestData.item(100, 3, 5000)).andExpect(status().isOk());

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_ORDER_CHANGED"));
		assertThat(gateway.calls()).isEmpty();

		String fresh = prepare(leeId).andExpect(jsonPath("$.amount").value(4500)).andReturn().getResponse()
				.getContentAsString().transform(body -> JsonPath.read(body, "$.orderId"));
		confirm(leeId, fresh, "tgen_lee2", 4500).andExpect(status().isOk());
	}

	@Test
	void rejectsPaymentAfterPurchaseStarted() throws Exception {
		String orderId = prepareOrderId(leeId);
		// 구매를 시작하려면 결제를 마친 참여자가 한 명 이상 있어야 한다(D4).
		confirm(parkId, prepareOrderId(parkId), "tgen_park", 3000).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/close").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/purchase/start").with(asActor(hostId)).with(csrf()))
				.andExpect(status().isOk());

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_NOT_OPEN"));
		prepare(parkId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_NOT_OPEN"));
		assertThat(gateway.calls()).extracting(FakePaymentGateway.ConfirmCall::paymentKey).containsExactly("tgen_park");
	}

	// CLOSED(마감 후 구매 시작 전)에도 결제할 수 있다(D2).
	@Test
	void allowsPaymentAfterClose() throws Exception {
		mockMvc.perform(post(base() + "/close").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());

		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isOk());
	}

	@Test
	void rejectsExpiredReadyAttempt() throws Exception {
		String orderId = prepareOrderId(leeId);
		CLOCK.set(NOW.plusSeconds(1800));

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_EXPIRED"));
		assertThat(gateway.calls()).isEmpty();
	}

	// 확정 거절은 FAILED로 남기고 409를 돌려준다. 다시 결제를 준비할 수 있다.
	@Test
	void recordsRejectionAndAllowsRetryWithNewAttempt() throws Exception {
		String orderId = prepareOrderId(leeId);
		gateway.behave("tgen_lee", Behavior.REJECT);

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_REJECTED"));
		assertThat(jdbcTemplate.queryForMap("SELECT status, failure_code FROM payment WHERE order_id = ?", orderId))
				.containsEntry("status", "FAILED").containsEntry("failure_code", "REJECT_CARD_PAYMENT");
		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_FAILED"));
		getMine(leeId).andExpectAll(jsonPath("$.state").value("UNPAID"), jsonPath("$.orderLocked").value(false));

		confirm(leeId, prepareOrderId(leeId), "tgen_lee_retry", 3000).andExpect(status().isOk());
	}

	// ── 응답 유실·재동기화 ──

	@Test
	void returnsAcceptedWhenResponseIsLostAndResolvesBySync() throws Exception {
		String orderId = prepareOrderId(leeId);
		gateway.behave("tgen_lee", Behavior.APPROVE_THEN_LOSE_RESPONSE);

		confirm(leeId, orderId, "tgen_lee", 3000)
				.andExpectAll(status().isAccepted(), jsonPath("$.state").value("CONFIRMING"),
						jsonPath("$.orderLocked").value(true));
		getMine(leeId).andExpect(jsonPath("$.state").value("CONFIRMING"));

		CLOCK.set(NOW.plusSeconds(31));
		sync(leeId).andExpectAll(status().isOk(), jsonPath("$.paid").value(1), jsonPath("$.confirming").value(0));

		getMine(leeId).andExpect(jsonPath("$.state").value("PAID"));
		assertThat(gateway.calls()).hasSize(1);
	}

	// ── 주문 잠금(D5) ──

	@Test
	void locksOrderWhilePaymentIsActive() throws Exception {
		String orderId = prepareOrderId(leeId);
		// 결제창만 연 상태(READY)는 주문을 잠그지 않는다.
		order(leeId, OrderTestData.item(100, 2, 5000)).andExpect(status().isOk());

		confirm(leeId, orderId, "tgen_lee", 3000).andExpect(status().isOk());

		order(leeId, OrderTestData.item(100, 1, 5000))
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("ORDER_LOCKED_BY_PAYMENT"));
		mockMvc.perform(delete(base() + "/participations/me").with(asActor(leeId)).with(csrf()))
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("ORDER_LOCKED_BY_PAYMENT"));
		order(parkId, OrderTestData.item(101, 2)).andExpect(status().isOk());
	}

	@Test
	void locksOrderWhileConfirmationIsUnresolved() throws Exception {
		String orderId = prepareOrderId(leeId);
		gateway.behave("tgen_lee", Behavior.TIMEOUT_BEFORE_APPROVAL);
		confirm(leeId, orderId, "tgen_lee", 3000).andExpect(status().isAccepted());

		order(leeId, OrderTestData.item(100, 1, 5000))
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("ORDER_LOCKED_BY_PAYMENT"));
	}

	// 철회한 참여자는 결제 시도 이력이 남아 있어도 A4·A10에서 미참여(404)다(결제 정책 A4, 주문 정책 P8과 같다).
	@Test
	void treatsWithdrawnMemberAsNotParticipating() throws Exception {
		prepareOrderId(leeId);
		mockMvc.perform(delete(base() + "/participations/me").with(asActor(leeId)).with(csrf()))
				.andExpect(status().isNoContent());

		getMine(leeId).andExpectAll(status().isNotFound(), jsonPath("$.code").value("PARTICIPATION_NOT_FOUND"));
		sync(leeId).andExpectAll(status().isNotFound(), jsonPath("$.code").value("PARTICIPATION_NOT_FOUND"));
	}

	// 승인 처리 중 구매 시작의 409 응답 문구에 확인 중 인원 수가 들어간다.
	@Test
	void reportsConfirmingCountWhenPurchaseStartIsBlocked() throws Exception {
		gateway.behave("tgen_lee", Behavior.TIMEOUT_BEFORE_APPROVAL);
		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isAccepted());
		gateway.behave("tgen_park", Behavior.TIMEOUT_BEFORE_APPROVAL);
		confirm(parkId, prepareOrderId(parkId), "tgen_park", 3000).andExpect(status().isAccepted());
		mockMvc.perform(post(base() + "/close").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());

		mockMvc.perform(post(base() + "/purchase/start").with(asActor(hostId)).with(csrf()))
				.andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_CONFIRMATION_IN_PROGRESS"),
						jsonPath("$.message").value(org.hamcrest.Matchers.containsString("2명")));
	}

	// 저장된 공급자와 현재 공급자가 다르면 503으로 제한하고 결제 상태를 바꾸지 않는다.
	@Test
	void rejectsConfirmOfOtherProviderWithServiceUnavailable() throws Exception {
		String orderId = prepareOrderId(leeId);
		jdbcTemplate.update("UPDATE payment SET provider = 'TOSS' WHERE order_id = ?", orderId);

		confirm(leeId, orderId, "tgen_lee", 3000).andExpectAll(status().isServiceUnavailable(),
				jsonPath("$.code").value("PAYMENT_PROVIDER_UNAVAILABLE"));

		assertThat(paymentStatus(orderId)).isEqualTo("READY");
		assertThat(gateway.calls()).isEmpty();
	}

	// ── Task 9-3: A5·A6·구매 시트 D17 ──

	// A5: 남은 금액 전체 환불, 응답은 A4. 다시 부르면 취소할 결제가 없다. 담당자는 취소할 결제가 없다.
	@Test
	void cancelsMyPaymentOverHttp() throws Exception {
		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isOk());

		cancelMine(leeId).andExpectAll(status().isOk(), jsonPath("$.state").value("REFUNDED"),
				jsonPath("$.refundedAmount").value(3000), jsonPath("$.refundPendingAmount").value(0),
				jsonPath("$.orderLocked").value(false), jsonPath("$.refundFailed").value(false),
				jsonPath("$.settlement").isEmpty(), header().string("X-Miri-Actor", Long.toString(leeId)));

		cancelMine(leeId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_NOT_CANCELLABLE"));
		cancelMine(hostId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PAYMENT_NOT_CANCELLABLE"));
		mockMvc.perform(post(base() + "/payments/me/cancel").with(csrf()).with(
				org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user(
						"lee@example.com")))
				.andExpect(status().is4xxClientError());
	}

	// A6: 담당자만. 구매 대상과 결제 미완료 참여자를 나누고 합계를 준다. 회원 ID·결제 키는 응답하지 않는다.
	@Test
	void showsPaymentStatusToHostOnly() throws Exception {
		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isOk());

		mockMvc.perform(get(base() + "/payments").with(asActor(hostId))).andExpectAll(status().isOk(),
				jsonPath("$.testMode").value(true), jsonPath("$.paidTotal").value(3000),
				jsonPath("$.confirmingCount").value(0),
				jsonPath("$.participants[*].nickname").value(org.hamcrest.Matchers.contains("host", "lee")),
				jsonPath("$.participants[0].paymentState").value("NOT_REQUIRED"),
				jsonPath("$.participants[1].paymentState").value("PAID"),
				jsonPath("$.participants[1].partialCancelable").value(true),
				jsonPath("$.excludedParticipants[*].nickname").value(org.hamcrest.Matchers.contains("park")),
				jsonPath("$.excludedParticipants[0].paymentState").value("UNPAID"),
				jsonPath("$.participants[1].memberId").doesNotExist(),
				jsonPath("$.participants[1].paymentKey").doesNotExist());
		mockMvc.perform(get(base() + "/payments").with(asActor(leeId)))
				.andExpectAll(status().isForbidden(), jsonPath("$.code").value("ACCESS_DENIED"));
	}

	// 구매 시트 D17: 구매 대상과 제외 참여자를 나누고, 대상 기준 수량·인원과 결제 금액·부분 취소 가능 여부를 준다.
	@Test
	void splitsPurchaseSheetIntoTargetsAndExcluded() throws Exception {
		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/close").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/purchase/start").with(asActor(hostId)).with(csrf()))
				.andExpect(status().isOk());

		mockMvc.perform(get(base() + "/purchase").with(asActor(hostId))).andExpectAll(status().isOk(),
				jsonPath("$.participants[*].nickname").value(org.hamcrest.Matchers.contains("host", "lee")),
				jsonPath("$.participants[0].paidAmount").isEmpty(),
				jsonPath("$.participants[1].paidAmount").value(3000),
				jsonPath("$.participants[1].partialCancelable").value(true),
				jsonPath("$.targetParticipantCount").value(2), jsonPath("$.totalQuantity").value(3),
				jsonPath("$.excludedParticipants[0].nickname").value("park"),
				jsonPath("$.excludedParticipants[0].reason").value("UNPAID"),
				jsonPath("$.excludedParticipants[0].items[0].actualQuantity").value(0),
				jsonPath("$.excludedParticipants[0].items[0].shortageReason").value("결제 미완료"));
	}

	// ── Task 9-4: A7·A8 ──

	// A7: 최초 확인 200(A4 본문에 수령 시각), 중복 409 PICKUP_ALREADY_CONFIRMED. A8: 사유 없음 400 INVALID_INPUT,
	// 규칙 위반 400 INVALID_PICKUP_ISSUE_REASON. 담당자는 정산 몫이 없다.
	@Test
	void confirmsPickupAndReportsIssueOverHttp() throws Exception {
		confirm(leeId, prepareOrderId(leeId), "tgen_lee", 3000).andExpect(status().isOk());
		confirm(parkId, prepareOrderId(parkId), "tgen_park", 3000).andExpect(status().isOk());
		pickup(leeId).andExpectAll(status().isConflict(), jsonPath("$.code").value("SETTLEMENT_NOT_ACTIONABLE"));
		mockMvc.perform(post(base() + "/close").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/purchase/start").with(asActor(hostId)).with(csrf())).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/purchase/apply-all").with(asActor(hostId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"overwrite\":false}")).andExpect(status().isOk());
		String amounts = "{\"amounts\":[{\"participationId\":%d,\"requestedAmount\":3000},{\"participationId\":%d,\"requestedAmount\":3000}]}"
				.formatted(participationId(leeId), participationId(parkId));
		mockMvc.perform(patch(base() + "/purchase/amounts").with(asActor(hostId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(amounts)).andExpect(status().isOk());
		mockMvc.perform(post(base() + "/purchase/confirm").with(asActor(hostId)).with(csrf()))
				.andExpect(status().isOk());

		pickup(leeId).andExpectAll(status().isOk(), jsonPath("$.settlement.status").value("RELEASED"),
				jsonPath("$.settlement.amount").value(3000), jsonPath("$.settlement.receivedAt").isNotEmpty(),
				header().string("X-Miri-Actor", Long.toString(leeId)));
		pickup(leeId).andExpectAll(status().isConflict(), jsonPath("$.code").value("PICKUP_ALREADY_CONFIRMED"));
		pickup(hostId).andExpectAll(status().isNotFound(), jsonPath("$.code").value("SETTLEMENT_NOT_FOUND"));

		issue(parkId, "{}").andExpectAll(status().isBadRequest(), jsonPath("$.code").value("INVALID_INPUT"));
		issue(parkId, "{\"reason\":\"줄\\n바꿈\"}").andExpectAll(status().isBadRequest(),
				jsonPath("$.code").value("INVALID_PICKUP_ISSUE_REASON"));
		issue(parkId, "{\"reason\":\"아직 못 받았어요\"}").andExpectAll(status().isOk(),
				jsonPath("$.settlement.status").value("ON_HOLD"), jsonPath("$.settlement.holdReason").value("NON_RECEIPT"),
				jsonPath("$.settlement.issueReason").value("아직 못 받았어요"));
		mockMvc.perform(get(base() + "/payments").with(asActor(hostId))).andExpectAll(status().isOk(),
				jsonPath("$.receiptPendingCount").value(1), jsonPath("$.releasedTotal").value(3000),
				jsonPath("$.onHoldTotal").value(3000), jsonPath("$.participants[2].issueReason").doesNotExist());
	}

	// ── 요청 계약 ──

	@Test
	void requiresExpectedActorHeaderAndStrictJson() throws Exception {
		String orderId = prepareOrderId(leeId);

		mockMvc.perform(post(base() + "/payments").with(authenticatedMember(leeId)).with(csrf()))
				.andExpectAll(status().isBadRequest(), jsonPath("$.code").value("INVALID_EXPECTED_ACTOR"));
		mockMvc.perform(post(base() + "/payments/" + orderId + "/confirm").with(asActor(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"paymentKey\":\"tgen\",\"amount\":\"3000\"}"))
				.andExpectAll(status().isBadRequest(), jsonPath("$.code").value("INVALID_INPUT"));
		mockMvc.perform(post(base() + "/payments/" + orderId + "/confirm").with(asActor(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"paymentKey\":\"공백 키\",\"amount\":3000}"))
				.andExpectAll(status().isBadRequest(), jsonPath("$.code").value("INVALID_INPUT"));
		mockMvc.perform(post(base() + "/payments").with(asActor(leeId)))
				.andExpect(status().isForbidden());
		assertThat(gateway.calls()).isEmpty();
	}

	// ── helpers ──

	private long createRecruitment() throws Exception {
		String body = mockMvc.perform(post("/api/recruitments").with(asActor(hostId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("""
						{"title":"결제 모집","cafeId":1,"pickupPlace":"AI공학관","deadlineAt":"%s",
						"expectedReturnAt":"%s","maxQuantity":30}""".formatted(DEADLINE, DEADLINE.plusMinutes(30))))
				.andExpect(status().isCreated()).andExpect(jsonPath("$.paymentRequired").value(true))
				.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.recruitmentId")).longValue();
	}

	private String base() {
		return "/api/recruitments/" + recruitmentId;
	}

	private ResultActions order(long memberId, String... items) throws Exception {
		return mockMvc.perform(put(base() + "/participations/me").with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(OrderTestData.order(items)));
	}

	private ResultActions prepare(long memberId) throws Exception {
		return mockMvc.perform(post(base() + "/payments").with(asActor(memberId)).with(csrf()));
	}

	private String prepareOrderId(long memberId) throws Exception {
		return prepare(memberId).andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()
				.transform(body -> JsonPath.read(body, "$.orderId"));
	}

	private ResultActions confirm(long memberId, String orderId, String paymentKey, int amount) throws Exception {
		return mockMvc.perform(post(base() + "/payments/" + orderId + "/confirm").with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"paymentKey\":\"%s\",\"amount\":%d}".formatted(paymentKey, amount)));
	}

	private ResultActions getMine(long memberId) throws Exception {
		return mockMvc.perform(get(base() + "/payments/me").with(asActor(memberId)));
	}

	private ResultActions pickup(long memberId) throws Exception {
		return mockMvc.perform(post(base() + "/participations/me/pickup-confirmation").with(asActor(memberId))
				.with(csrf()));
	}

	private ResultActions issue(long memberId, String body) throws Exception {
		return mockMvc.perform(post(base() + "/participations/me/pickup-issue").with(asActor(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private long participationId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private ResultActions cancelMine(long memberId) throws Exception {
		return mockMvc.perform(post(base() + "/payments/me/cancel").with(asActor(memberId)).with(csrf()));
	}

	private ResultActions sync(long memberId) throws Exception {
		return mockMvc.perform(post(base() + "/payments/sync").with(asActor(memberId)).with(csrf()));
	}

	private String paymentStatus(String orderId) {
		return jdbcTemplate.queryForObject("SELECT status FROM payment WHERE order_id = ?", String.class, orderId);
	}

	private String idempotencyKey(String orderId) {
		return jdbcTemplate.queryForObject("SELECT BIN_TO_UUID(confirm_idempotency_key) FROM payment WHERE order_id = ?",
				String.class, orderId);
	}

}
