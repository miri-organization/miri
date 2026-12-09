package com.miri.backend.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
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
import com.miri.backend.payment.domain.SettlementHoldReason;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentStatusResponse;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.FakePaymentGateway.CancelBehavior;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * Task 9-4: 수령 확인(A7)·미수령 신고(A8)와 모의 정산 상태 전이(설계서 5.3, D8·D9·D20). Fake 결제 공급자와 Testcontainers MySQL을
 * 쓰며 실제 토스 API를 부르지 않는다. 매 테스트 끝에 정산 불변식(RELEASED면 수령 확인 + 필요한 환불 완료, 진행 중 환불 없음)을 확인한다.
 *
 * <pre>
 * host 담당자, lee·park·kim 참여자. 모두 크로플 1 (3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PickupSettlementTests {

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

	private long kimId;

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
		kimId = fixture.member("kim@example.com", "kim");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, new RecruitmentRequest("결제 모집", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 30)).recruitmentId();
		for (long member : List.of(hostId, leeId, parkId, kimId)) {
			participationService.replaceMyOrder(member, recruitmentId,
					new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 1))));
		}
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		try {
			assertSettlementInvariants();
		}
		finally {
			executor.shutdownNow();
			assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
			gateway.reset();
			fixture.deleteAll();
		}
	}

	// ── 수령 확인과 정산 완료 ──

	// 필요한 환불이 없으면(요청 = 결제) 수령 확인으로 바로 모의 정산 완료다. 수령 시각이 기록된다.
	@Test
	void releasesSettlementOnReceiptWhenNoRefundIsNeeded() {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 3000));

		MyPaymentResponse mine = paymentService.confirmPickup(leeId, recruitmentId);

		assertThat(mine.settlement().status()).isEqualTo(SettlementStatus.RELEASED);
		assertThat(mine.settlement().receivedAt()).isEqualTo(NOW);
		assertThat(settlement(leeId)).containsEntry("status", "RELEASED");
	}

	// 차액 환불이 먼저 완료되고 수령을 확인하면 완료.
	@Test
	void releasesWhenReceiptFollowsCompletedRefund() {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));
		assertThat(settlement(leeId)).containsEntry("status", "WAITING");

		assertThat(paymentService.confirmPickup(leeId, recruitmentId).settlement().status())
				.isEqualTo(SettlementStatus.RELEASED);
	}

	// 수령을 먼저 확인했는데 차액 환불이 미확정이면 대기로 남고, 환불 완료가 반영될 때 완료된다(나중에 온 쪽이 완료시킨다).
	@Test
	void releasesWhenRefundCompletesAfterReceipt() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		confirmPurchase(Map.of(leeId, 2000));

		MyPaymentResponse mine = paymentService.confirmPickup(leeId, recruitmentId);
		assertThat(mine.settlement().status()).isEqualTo(SettlementStatus.WAITING);
		assertThat(mine.settlement().receivedAt()).isNotNull();
		assertThat(mine.refundPendingAmount()).isEqualTo(1000);

		gateway.lookupUnavailable(false);
		assertThat(paymentService.sync(leeId, recruitmentId).refunded()).isEqualTo(1);
		assertThat(settlement(leeId)).containsEntry("status", "RELEASED");
	}

	// 환불 실패 보류(REFUND_INCOMPLETE)에서도 수령 사실은 기록하고 보류는 유지한다. 미수령 신고는 받지 않는다.
	@Test
	void recordsReceiptButKeepsHoldWhenRefundIsIncomplete() {
		gateway.partialCancelable("tgen_" + leeId, false);
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));

		MyPaymentResponse mine = paymentService.confirmPickup(leeId, recruitmentId);

		assertThat(mine.settlement().status()).isEqualTo(SettlementStatus.ON_HOLD);
		assertThat(mine.settlement().holdReason()).isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
		assertThat(mine.settlement().receivedAt()).isEqualTo(NOW);
		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "못 받았어요"),
				ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		assertError(() -> paymentService.confirmPickup(leeId, recruitmentId), ErrorCode.PICKUP_ALREADY_CONFIRMED);
	}

	@Test
	void rejectsIssueReportWhileRefundIsIncompleteBeforeReceipt() {
		gateway.partialCancelable("tgen_" + leeId, false);
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));

		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "못 받았어요"),
				ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		assertThat(settlement(leeId)).containsEntry("hold_reason", "REFUND_INCOMPLETE");
	}

	// ── 중복 요청 ──

	// 두 번째 수령 확인은 409이며 수령 시각과 상태를 바꾸지 않는다(최초 확인만 Task 10 실적·포인트의 근거).
	@Test
	void rejectsDuplicateReceiptWithoutChangingData() {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));
		paymentService.confirmPickup(leeId, recruitmentId);
		Map<String, Object> before = settlement(leeId);

		CLOCK.set(NOW.plusSeconds(60));
		assertError(() -> paymentService.confirmPickup(leeId, recruitmentId), ErrorCode.PICKUP_ALREADY_CONFIRMED);

		assertThat(settlement(leeId)).isEqualTo(before);
	}

	// 동시에 두 번 수령 확인해도 하나만 성공하고 수령 시각은 한 번만 기록된다(모집글 행 잠금으로 직렬화).
	@Test
	void allowsOnlyOneOfConcurrentReceipts() throws Exception {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));

		List<Object> results = concurrently(() -> paymentService.confirmPickup(leeId, recruitmentId),
				() -> paymentService.confirmPickup(leeId, recruitmentId));

		assertThat(results).filteredOn(MyPaymentResponse.class::isInstance).hasSize(1);
		assertThat(results).filteredOn(ErrorCode.PICKUP_ALREADY_CONFIRMED::equals).hasSize(1);
		assertThat(settlement(leeId)).containsEntry("status", "RELEASED");
	}

	// ── 미수령 신고 ──

	// 미수령 신고는 그 몫만 보류하고 환불을 만들지 않는다. 나중에 수령을 확인하면 보류가 풀리고 완료된다.
	@Test
	void holdsOnIssueReportAndReleasesOnLaterReceipt() {
		pay(leeId);
		pay(parkId);
		confirmPurchase(Map.of(leeId, 2000, parkId, 3000));
		int refundsBefore = count("payment_cancel");

		MyPaymentResponse reported = paymentService.reportPickupIssue(leeId, recruitmentId, "  아직 못 받았어요 ");

		assertThat(reported.settlement().status()).isEqualTo(SettlementStatus.ON_HOLD);
		assertThat(reported.settlement().holdReason()).isEqualTo(SettlementHoldReason.NON_RECEIPT);
		assertThat(reported.settlement().issueReason()).isEqualTo("아직 못 받았어요");
		assertThat(count("payment_cancel")).isEqualTo(refundsBefore);
		assertThat(settlement(parkId)).containsEntry("status", "WAITING");
		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "또 신고"),
				ErrorCode.SETTLEMENT_NOT_ACTIONABLE);

		MyPaymentResponse received = paymentService.confirmPickup(leeId, recruitmentId);

		assertThat(received.settlement().status()).isEqualTo(SettlementStatus.RELEASED);
		assertThat(received.settlement().holdReason()).isNull();
		assertThat(received.settlement().issueReason()).isNull();
		assertThat(count("payment_cancel")).isEqualTo(refundsBefore);
	}

	// 신고 뒤 수령 확인했지만 차액 환불이 미확정이면 보류는 풀리고 대기로 남는다.
	@Test
	void returnsToWaitingWhenReceivedAfterIssueWithPendingRefund() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		confirmPurchase(Map.of(leeId, 2000));
		paymentService.reportPickupIssue(leeId, recruitmentId, "못 받음");

		MyPaymentResponse received = paymentService.confirmPickup(leeId, recruitmentId);

		assertThat(received.settlement().status()).isEqualTo(SettlementStatus.WAITING);
		assertThat(received.settlement().holdReason()).isNull();
	}

	@Test
	void rejectsIssueReportAfterReceiptAndInvalidReasons() {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));

		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "줄\n바꿈"),
				ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "   "),
				ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "가".repeat(101)),
				ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		paymentService.confirmPickup(leeId, recruitmentId);
		assertError(() -> paymentService.reportPickupIssue(leeId, recruitmentId, "못 받음"),
				ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
	}

	// A7과 A8이 동시에 와도 잠금으로 직렬화된다. 어느 쪽이 먼저든 수령 확인은 성공하고 최종 상태는 수령 확인·보류 없음이다.
	@Test
	void serializesConcurrentReceiptAndIssueReport() throws Exception {
		pay(leeId);
		confirmPurchase(Map.of(leeId, 2000));

		List<Object> results = concurrently(() -> paymentService.confirmPickup(leeId, recruitmentId),
				() -> paymentService.reportPickupIssue(leeId, recruitmentId, "못 받음"));

		assertThat(results.getFirst()).isInstanceOf(MyPaymentResponse.class);
		// A8이 먼저면 성공, A7 뒤면 409.
		assertThat(results.get(1)).satisfiesAnyOf(
				result -> assertThat(result).isEqualTo(ErrorCode.SETTLEMENT_NOT_ACTIONABLE),
				result -> assertThat(result).isInstanceOf(MyPaymentResponse.class));
		assertThat(settlement(leeId)).containsEntry("status", "RELEASED").containsEntry("hold_reason", null);
	}

	// 환불 완료 반영과 수령 확인이 동시에 와도 최종 상태는 모의 정산 완료다.
	@Test
	void releasesWhenRefundCompletionAndReceiptRace() throws Exception {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		confirmPurchase(Map.of(leeId, 2000));
		gateway.lookupUnavailable(false);

		List<Object> results = concurrently(() -> paymentService.confirmPickup(leeId, recruitmentId),
				() -> paymentService.sync(hostId, recruitmentId));

		assertThat(results).doesNotHaveAnyElementsOfTypes(ErrorCode.class);
		assertThat(settlement(leeId)).containsEntry("status", "RELEASED");
	}

	// ── 권한·상태 ──

	// 실제 거래 당사자(본인 정산 몫)만. 담당자·미결제 제외자·0원 참여자는 몫이 없다. 구매 확정 전에는 불가.
	@Test
	void allowsOnlyOwnSettlementAfterPurchaseConfirm() {
		pay(leeId);
		pay(kimId);
		startPurchase();
		assertError(() -> paymentService.confirmPickup(leeId, recruitmentId), ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		finishPurchase(Map.of(leeId, 3000, kimId, 0));

		assertError(() -> paymentService.confirmPickup(hostId, recruitmentId), ErrorCode.SETTLEMENT_NOT_FOUND);
		assertError(() -> paymentService.confirmPickup(parkId, recruitmentId), ErrorCode.SETTLEMENT_NOT_FOUND);
		assertError(() -> paymentService.confirmPickup(kimId, recruitmentId), ErrorCode.SETTLEMENT_NOT_FOUND);
		long outsider = fixture.member("out@example.com", "out");
		assertError(() -> paymentService.reportPickupIssue(outsider, recruitmentId, "못 받음"),
				ErrorCode.SETTLEMENT_NOT_FOUND);
		assertThat(settlement(leeId)).containsEntry("received_at", null);
	}

	// 담당자의 모집 완료는 참여자 수령 확인이 아니다. 완료 뒤에도 정산은 대기이고 참여자가 확인할 수 있다.
	@Test
	void separatesHostCompletionFromParticipantReceipt() {
		pay(leeId);
		pay(parkId);
		confirmPurchase(Map.of(leeId, 3000, parkId, 3000));
		CLOCK.set(NOW.plusSeconds(40_000));
		purchaseService.complete(hostId, recruitmentId);

		assertThat(settlement(leeId)).containsEntry("status", "WAITING").containsEntry("received_at", null);
		PaymentStatusResponse status = paymentService.getStatus(hostId, recruitmentId);
		assertThat(status.receiptPendingCount()).isEqualTo(2);

		paymentService.confirmPickup(leeId, recruitmentId);

		status = paymentService.getStatus(hostId, recruitmentId);
		assertThat(status.receiptPendingCount()).isEqualTo(1);
		assertThat(status.releasedTotal()).isEqualTo(3000);
		assertThat(status.waitingTotal()).isEqualTo(3000);
		assertThat(status.participants()).filteredOn(row -> row.nickname().equals("lee")).singleElement()
				.satisfies(row -> {
					assertThat(row.receivedAt()).isNotNull();
					assertThat(row.settlementStatus()).isEqualTo(SettlementStatus.RELEASED);
				});
		assertThat(status.participants()).filteredOn(row -> row.nickname().equals("park")).singleElement()
				.satisfies(row -> assertThat(row.receivedAt()).isNull());
	}

	// ── helpers ──

	private void pay(long memberId) {
		String orderId = paymentService.prepare(memberId, recruitmentId).orderId();
		paymentService.confirm(memberId, recruitmentId, orderId, "tgen_" + memberId, 3000);
	}

	private void startPurchase() {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	/** 구매 시작부터 확정까지. 요청 금액 0은 전량 미구매로 기록한다. */
	private void confirmPurchase(Map<Long, Integer> amounts) {
		startPurchase();
		finishPurchase(amounts);
	}

	private void finishPurchase(Map<Long, Integer> amounts) {
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		amounts.forEach((member, amount) -> {
			if (amount == 0) {
				purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
						List.of(new PurchaseItemsRequest.Item(orderItemId(member), 0, "품절"))));
			}
			else {
				purchaseService.saveAmounts(hostId, recruitmentId, new PurchaseAmountsRequest(
						List.of(new PurchaseAmountsRequest.Item(participationId(member), amount))));
			}
		});
		purchaseService.confirm(hostId, recruitmentId);
	}

	/** 두 요청을 동시에 출발시키고 결과(성공 응답 또는 오류 코드)를 순서대로 돌려준다. */
	private List<Object> concurrently(Callable<?> first, Callable<?> second) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Object>> futures = new ArrayList<>();
		for (Callable<?> call : List.of(first, second)) {
			futures.add(executor.submit(() -> {
				start.await();
				try {
					return call.call();
				}
				catch (BusinessException ex) {
					return ex.getErrorCode();
				}
			}));
		}
		start.countDown();
		List<Object> results = new ArrayList<>();
		for (Future<Object> future : futures) {
			results.add(future.get(30, TimeUnit.SECONDS));
		}
		return results;
	}

	private long participationId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private long orderItemId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM order_item WHERE participation_id = ?", Long.class,
				participationId(memberId));
	}

	private Map<String, Object> settlement(long memberId) {
		return jdbcTemplate.queryForMap("SELECT s.amount, s.status, s.hold_reason, s.issue_reason, s.received_at, "
				+ "s.released_at FROM settlement s JOIN payment p ON p.id = s.payment_id WHERE p.member_id = ?",
				memberId);
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	/** I5: RELEASED이면 수령 확인이 있고, 필요한 환불(결제 − 정산)이 완료됐으며 진행 중 환불이 없다. */
	private void assertSettlementInvariants() {
		List<Map<String, Object>> broken = jdbcTemplate.queryForList("""
				SELECT s.id FROM settlement s JOIN payment p ON p.id = s.payment_id
				WHERE s.status = 'RELEASED' AND (s.received_at IS NULL
				  OR p.refunded_amount <> p.amount - s.amount OR p.refund_reserved_amount <> p.refunded_amount)
				""");
		assertThat(broken).as("정산 완료 불변식").isEmpty();
	}

	private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
	}

}
