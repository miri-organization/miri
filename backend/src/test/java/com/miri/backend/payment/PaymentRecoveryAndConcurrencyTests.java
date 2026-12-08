package com.miri.backend.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentSyncResponse;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.FakePaymentGateway.Behavior;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.payment.service.PaymentService.ConfirmOutcome;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 승인 결과 미확정의 복구(타임아웃, 응답 유실, 승인 기한)와 승인·구매 시작·모집 취소의 경쟁(D19, D21).
 * Fake 결제 공급자로 장애를 주입하고 실제 Testcontainers MySQL을 쓴다. 실제 토스 API를 부르지 않는다.
 *
 * <pre>
 * host 담당자: 크로플 1 / lee: 크로플 1 (3,000원) / park: 크로플 1 (3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PaymentRecoveryAndConcurrencyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private PaymentService paymentService;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private FakePaymentGateway gateway;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final ExecutorService executor = Executors.newFixedThreadPool(2);

	private RecruitmentFixture fixture;

	private long hostId;

	private long leeId;

	private long parkId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		gateway.reset();
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		parkId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, new RecruitmentRequest("결제 모집", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 30)).recruitmentId();
		order(hostId);
		order(leeId);
		order(parkId);
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		gateway.reset();
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// ── 응답 유실·타임아웃 복구 ──

	// 외부 승인 성공 후 응답 유실: 같은 멱등키 재요청은 PG의 첫 처리 결과를 돌려받아 PAID가 된다(PoC P3).
	@Test
	void recoversLostResponseBySameIdempotencyKey() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.APPROVE_THEN_LOSE_RESPONSE);

		ConfirmOutcome lost = paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000);
		assertThat(lost.pending()).isTrue();
		assertThat(status(orderId)).isEqualTo("CONFIRMING");

		ConfirmOutcome retried = paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000);

		assertThat(retried.pending()).isFalse();
		assertThat(retried.payment().state()).isEqualTo(MyPaymentResponse.State.PAID);
		assertThat(gateway.calls()).hasSize(2).extracting(FakePaymentGateway.ConfirmCall::idempotencyKey)
				.containsOnly(gateway.calls().getFirst().idempotencyKey());
		assertThat(gateway.calls()).allSatisfy(call -> assertThat(call.inTransaction()).isFalse());
	}

	// 승인 요청이 PG에 닿기 전에 타임아웃: 재동기화가 조회로 인증만 된 결제(IN_PROGRESS)를 찾아 같은 키로 다시 승인한다.
	@Test
	void resyncsTimedOutConfirmationWithinWindow() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.TIMEOUT_BEFORE_APPROVAL);
		assertThat(paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000).pending()).isTrue();

		// 진행 중인 요청과 겹치지 않도록 30초 안에는 처리하지 않는다.
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 0, 0));
		assertThat(gateway.lookups()).isZero();

		CLOCK.set(NOW.plusSeconds(31));
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(1, 0, 0));

		assertThat(status(orderId)).isEqualTo("PAID");
		assertThat(gateway.calls()).hasSize(2).extracting(FakePaymentGateway.ConfirmCall::idempotencyKey)
				.containsOnly(gateway.calls().getFirst().idempotencyKey());
	}

	// 승인 기한(10분)이 지난 미승인 결제는 다시 승인하지 않고 실패로 확정한다. 주문 잠금이 풀리고 다시 결제할 수 있다.
	@Test
	void failsUnconfirmedPaymentAfterConfirmWindow() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.TIMEOUT_BEFORE_APPROVAL);
		paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000);

		CLOCK.set(NOW.plusSeconds(601));
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 1, 0));

		assertThat(jdbcTemplate.queryForMap("SELECT status, failure_code FROM payment WHERE order_id = ?", orderId))
				.containsEntry("status", "FAILED").containsEntry("failure_code", "CONFIRM_WINDOW_EXPIRED");
		assertThat(gateway.calls()).hasSize(1);
		assertThat(paymentService.getMine(leeId, recruitmentId).orderLocked()).isFalse();
		paymentService.confirm(leeId, recruitmentId, prepare(leeId), "tgen_lee_2", 3000);
	}

	// PG 조회가 실패하면 실패로 단정하지 않고 미확정으로 둔다. 새 멱등키도 만들지 않는다.
	@Test
	void keepsConfirmingWhenLookupIsUnavailable() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.APPROVE_THEN_LOSE_RESPONSE);
		paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000);
		gateway.lookupUnavailable(true);

		CLOCK.set(NOW.plusSeconds(700));
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 0, 1));
		assertThat(status(orderId)).isEqualTo("CONFIRMING");

		gateway.lookupUnavailable(false);
		assertThat(paymentService.sync(hostId, recruitmentId)).isEqualTo(new PaymentSyncResponse(1, 0, 0));
		assertThat(gateway.calls()).hasSize(1);
	}

	// 확정 거절(승인 기한 만료)은 실패, 결과 미확정과 구분한다.
	@Test
	void distinguishesDefinitiveRejectionFromUnknown() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.SESSION_EXPIRED);

		assertThatThrownBy(() -> paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000))
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_REJECTED);
		assertThat(jdbcTemplate.queryForObject("SELECT failure_code FROM payment WHERE order_id = ?", String.class,
				orderId)).isEqualTo("NOT_FOUND_PAYMENT_SESSION");
	}

	// ── 승인과 구매 시작·모집 취소의 경쟁(D19, D21) ──

	// 승인이 PG 응답을 기다리는 동안(CONFIRMING) 구매 시작과 모집 취소는 일시 제한된다. 잠금을 쥐지 않으므로 바로 409가 온다.
	@Test
	void blocksPurchaseStartAndCancelWhileConfirming() throws Exception {
		String orderId = prepare(leeId);
		recruitmentService.close(hostId, recruitmentId);
		gateway.behave("tgen_lee", Behavior.BLOCK_THEN_APPROVE);

		Future<ConfirmOutcome> confirming = executor
				.submit(() -> paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000));
		assertThat(gateway.awaitEntered("tgen_lee", 10)).as("PG 호출 진입").isTrue();

		assertError(() -> purchaseService.start(hostId, recruitmentId), ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS);
		assertError(() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null)),
				ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS);
		assertThat(gateway.calls().getFirst().inTransaction()).isFalse();

		gateway.release("tgen_lee");
		assertThat(confirming.get(10, TimeUnit.SECONDS).payment().state()).isEqualTo(MyPaymentResponse.State.PAID);
		purchaseService.start(hostId, recruitmentId);
		assertThat(recruitmentStatus()).isEqualTo("PURCHASING");
	}

	// 구매 시작이 먼저면 이후 승인은 PG를 부르지 않고 409다. 결제창만 연 시도(READY)는 구매 시작을 막지 않는다.
	@Test
	void rejectsConfirmAfterPurchaseStartWithoutCallingGateway() {
		String orderId = prepare(leeId);
		recruitmentService.close(hostId, recruitmentId);

		purchaseService.start(hostId, recruitmentId);

		assertError(() -> paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000),
				ErrorCode.PAYMENT_NOT_OPEN);
		assertThat(gateway.calls()).isEmpty();
		assertThat(status(orderId)).isEqualTo("READY");
	}

	@Test
	void rejectsConfirmAfterCancelWithoutCallingGateway() {
		String orderId = prepare(leeId);

		recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null));

		assertError(() -> paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000),
				ErrorCode.PAYMENT_NOT_OPEN);
		assertThat(gateway.calls()).isEmpty();
	}

	// 결과 미확정이 남아 있으면 재동기화로 정리될 때까지 구매 시작을 제한하고, 정리되면 시작할 수 있다.
	@Test
	void blocksPurchaseStartUntilUnresolvedConfirmationIsResolved() {
		String orderId = prepare(leeId);
		gateway.behave("tgen_lee", Behavior.APPROVE_THEN_LOSE_RESPONSE);
		paymentService.confirm(leeId, recruitmentId, orderId, "tgen_lee", 3000);
		recruitmentService.close(hostId, recruitmentId);

		assertError(() -> purchaseService.start(hostId, recruitmentId), ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS);

		CLOCK.set(NOW.plusSeconds(31));
		assertThat(paymentService.sync(hostId, recruitmentId)).isEqualTo(new PaymentSyncResponse(1, 0, 0));
		purchaseService.start(hostId, recruitmentId);
	}

	// 두 탭의 다른 시도: 먼저 승인한 시도만 결제되고, 다른 시도는 PG를 부르지 않고 409다.
	@Test
	void allowsOnlyOnePaymentPerMemberAcrossTabs() {
		String first = prepare(leeId);
		String second = prepare(leeId);

		paymentService.confirm(leeId, recruitmentId, first, "tgen_first", 3000);

		assertError(() -> paymentService.confirm(leeId, recruitmentId, second, "tgen_second", 3000),
				ErrorCode.PAYMENT_ALREADY_COMPLETED);
		assertThat(gateway.calls()).extracting(FakePaymentGateway.ConfirmCall::paymentKey).containsExactly("tgen_first");
	}

	// ── 결제 비활성화 모집의 기존 동작 ──

	@Test
	void keepsExistingBehaviorWithoutPaymentRequirement() {
		jdbcTemplate.update("UPDATE recruitment SET payment_required = FALSE WHERE id = ?", recruitmentId);
		jdbcTemplate.update("INSERT INTO payment (recruitment_id, member_id, order_id, provider, amount, "
				+ "order_fingerprint, status, payment_key, confirm_started_at, confirm_idempotency_key, created_at, "
				+ "updated_at) VALUES (?, ?, 'miri-legacy', 'FAKE', 3000, UNHEX(SHA2('x', 256)), 'CONFIRMING', 'pk', "
				+ "UTC_TIMESTAMP(6), UNHEX(REPLACE(UUID(), '-', '')), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))",
				recruitmentId, leeId);

		order(leeId);
		participationService.withdraw(parkId, recruitmentId);
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
		assertThat(recruitmentStatus()).isEqualTo("PURCHASING");
	}

	// ── helpers ──

	private void order(long memberId) {
		participationService.replaceMyOrder(memberId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 1))));
	}

	private String prepare(long memberId) {
		return paymentService.prepare(memberId, recruitmentId).orderId();
	}

	private String status(String orderId) {
		return jdbcTemplate.queryForObject("SELECT status FROM payment WHERE order_id = ?", String.class, orderId);
	}

	private String recruitmentStatus() {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, recruitmentId);
	}

	private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
	}

}
