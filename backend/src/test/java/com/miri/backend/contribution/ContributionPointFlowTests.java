package com.miri.backend.contribution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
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
import com.miri.backend.contribution.dto.ContributionPointResponse;
import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.domain.SettlementHoldReason;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.FakePaymentGateway.CancelBehavior;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * Task 10-1 기여 포인트의 정책·만료·동시성(feedback-improvement-design §3.1, §7, §8, §12). Fake 결제 공급자와 Testcontainers
 * MySQL을 쓰며 실제 토스 API를 부르지 않는다. 매 테스트 끝에 원장 불변식을 확인한다.
 *
 * <pre>
 * host 담당자, lee·park·kim 참여자. 기본 주문은 크로플 1(3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class ContributionPointFlowTests {

	private static final Instant NOW = Instant.parse("2026-12-09T01:00:00Z");

	private static final Instant EXPIRY = NOW.plus(Duration.ofDays(7));

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private ContributionPointService contributionPointService;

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

	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	private RecruitmentFixture fixture;

	private PointScenario scenario;

	private long hostId;

	private long leeId;

	private long parkId;

	private long kimId;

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
		scenario = new PointScenario(jdbcTemplate, CLOCK, recruitmentService, participationService, paymentService,
				purchaseService);
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		try {
			scenario.assertLedgerInvariants();
		}
		finally {
			executor.shutdownNow();
			assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
			gateway.reset();
			fixture.deleteAll();
		}
	}

	// ── 최초 지급과 예약 ──

	// 포인트 쓰기 전에는 계정 없이 5P를 표시하고, 첫 예약에서 초기 지급과 예약을 기록한다. 초기 지급은 한 번뿐이다.
	@Test
	void grantsWelcomeOnceAndReservesOnFirstParticipation() {
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(5, 0));
		assertThat(scenario.count("point_account")).isZero();

		long first = scenario.recruitment(hostId);
		long second = scenario.recruitment(hostId);
		scenario.order(leeId, first);

		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 1));
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE");
		Map<String, Object> reserve = jdbcTemplate.queryForMap(
				"SELECT recruitment_id, participation_id, expires_at, created_at FROM point_ledger WHERE kind = 'RESERVE'");
		assertThat(reserve).containsEntry("recruitment_id", first)
				.containsEntry("participation_id", scenario.participationId(leeId, first));
		assertThat(((java.time.LocalDateTime) reserve.get("expires_at")))
				.isEqualTo(((java.time.LocalDateTime) reserve.get("created_at")).plusDays(7));

		scenario.order(leeId, second);

		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(3, 2));
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RESERVE");
	}

	// 담당자 본인 주문과 결제 필수가 아닌 모집은 포인트를 쓰지 않는다. 계정도 만들지 않는다.
	@Test
	void excludesHostOrderAndRecruitmentWithoutPayment() {
		long paid = scenario.recruitment(hostId);
		long free = scenario.freeRecruitment(hostId);

		scenario.order(hostId, paid);
		scenario.order(leeId, free);
		scenario.order(leeId, free, 2);
		participationService.withdraw(leeId, free);
		scenario.order(parkId, free);
		scenario.confirmPurchase(hostId, free, Map.of(parkId, 3000));
		recruitmentService.cancel(hostId, paid, new CancelRequest("취소", null));

		assertThat(scenario.count("point_account")).isZero();
		assertThat(scenario.count("point_ledger")).isZero();
		assertThat(contributionPointService.getMine(hostId)).isEqualTo(new ContributionPointResponse(5, 0));
	}

	// 기존 주문 수정과 결제 취소 후 재결제는 다시 예약하지 않는다. 철회하면 반환하고 다시 참여하면 새 참여로 예약한다.
	@Test
	void reservesOncePerParticipationAcrossEditsRepaymentAndRejoin() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		long firstParticipation = scenario.participationId(leeId, recruitment);

		scenario.order(leeId, recruitment, 2);
		scenario.pay(leeId, recruitment);
		paymentService.cancelMine(leeId, recruitment);
		scenario.order(leeId, recruitment, 1);
		scenario.pay(leeId, recruitment, "tgen_repay");
		paymentService.cancelMine(leeId, recruitment);
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE");

		participationService.withdraw(leeId, recruitment);
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RETURN:WITHDRAWN");
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(5, 0));

		scenario.order(leeId, recruitment);

		assertThat(scenario.participationId(leeId, recruitment)).isNotEqualTo(firstParticipation);
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RETURN:WITHDRAWN", "RESERVE");
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 1));
	}

	// 잔액이 없으면 결제 필수 모집의 신규 참여만 막는다. 주문·원장은 그대로이고, 기존 주문 수정과 다른 흐름은 계속된다.
	@Test
	void blocksOnlyNewPaidParticipationWhenBalanceIsEmpty() {
		List<Long> recruitments = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			recruitments.add(scenario.recruitment(hostId));
		}
		for (long recruitment : recruitments.subList(0, 5)) {
			scenario.order(leeId, recruitment);
		}
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(0, 5));
		List<Map<String, Object>> before = scenario.pointRows();
		int participations = scenario.count("participation");

		assertError(() -> scenario.order(leeId, recruitments.get(5)), ErrorCode.INSUFFICIENT_CONTRIBUTION_POINTS);

		assertThat(scenario.pointRows()).isEqualTo(before);
		assertThat(scenario.count("participation")).isEqualTo(participations);
		assertThat(jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitments.get(5))).isZero();
		// 기존 주문 수정, 결제, 결제 비필수 모집, 다른 회원은 영향받지 않는다.
		scenario.order(leeId, recruitments.getFirst(), 3);
		scenario.pay(leeId, recruitments.getFirst());
		scenario.order(leeId, scenario.freeRecruitment(hostId));
		scenario.order(parkId, recruitments.get(5));
		assertThat(scenario.pointRows()).hasSize(before.size() + 3);
	}

	// ── 반환 ──

	// 모집 취소는 그 모집의 미종결 예약을 모두 반환한다. PG 환불이 실패해도 반환은 유지된다.
	@Test
	void returnsAllReservationsOnCancelRegardlessOfRefundResult() {
		long recruitment = scenario.recruitment(hostId);
		long other = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		scenario.order(parkId, recruitment);
		scenario.order(leeId, other);
		gateway.behaveOnCancel(PointScenario.paymentKey(leeId, recruitment), CancelBehavior.REJECT);
		scenario.pay(leeId, recruitment);

		recruitmentService.cancel(hostId, recruitment, new CancelRequest("취소", null));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payment_cancel WHERE status = 'FAILED'",
				Integer.class)).isEqualTo(1);
		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("RETURN:RECRUITMENT_CANCELLED");
		assertThat(scenario.resolutions(parkId, recruitment)).containsExactly("RETURN:RECRUITMENT_CANCELLED");
		assertThat(scenario.resolutions(leeId, other)).isEmpty();
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 1));
		assertThat(contributionPointService.getMine(parkId)).isEqualTo(new ContributionPointResponse(5, 0));
	}

	// 구매 시작 시 결제하지 않아 제외된 참여자만 반환한다. 시작이 실패하면 포인트도 바뀌지 않는다.
	@Test
	void returnsUnpaidParticipantsOnPurchaseStart() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(hostId, recruitment);
		scenario.order(leeId, recruitment);
		scenario.order(parkId, recruitment);
		recruitmentService.close(hostId, recruitment);
		List<Map<String, Object>> before = scenario.pointRows();
		assertError(() -> purchaseService.start(hostId, recruitment), ErrorCode.NO_PAID_PARTICIPANTS);
		assertThat(scenario.pointRows()).isEqualTo(before);
		// 마감 뒤에도 결제할 수 있다.
		scenario.pay(leeId, recruitment);

		purchaseService.start(hostId, recruitment);

		assertThat(scenario.resolutions(leeId, recruitment)).isEmpty();
		assertThat(scenario.resolutions(parkId, recruitment)).containsExactly("RETURN:UNPAID_EXCLUDED");
		assertThat(scenario.ledger(hostId)).isEmpty();
	}

	// 구매 확정: 전량 미구매와 0원(실제 구매 있음)은 반환, 일부 구매를 포함한 양수 정산 몫은 유지한다.
	@Test
	void returnsReservationsWithoutSettlementOnConfirm() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment, 2);
		scenario.order(parkId, recruitment);
		scenario.order(kimId, recruitment);
		for (long member : List.of(leeId, parkId, kimId)) {
			scenario.pay(member, recruitment);
		}
		scenario.startPurchase(hostId, recruitment);
		purchaseService.applyAll(hostId, recruitment, new com.miri.backend.purchase.dto.ApplyAllRequest(false));
		// lee는 2개 중 1개만 구매(일부 구매)하고 3,000원, park은 품절, kim은 구매했지만 0원.
		purchaseService.recordItems(hostId, recruitment, new com.miri.backend.purchase.dto.PurchaseItemsRequest(List.of(
				new com.miri.backend.purchase.dto.PurchaseItemsRequest.Item(scenario.orderItemId(leeId, recruitment), 1,
						"품절"),
				new com.miri.backend.purchase.dto.PurchaseItemsRequest.Item(scenario.orderItemId(parkId, recruitment),
						0, "품절"))));
		purchaseService.saveAmounts(hostId, recruitment, new com.miri.backend.purchase.dto.PurchaseAmountsRequest(List.of(
				new com.miri.backend.purchase.dto.PurchaseAmountsRequest.Item(scenario.participationId(leeId, recruitment),
						3000),
				new com.miri.backend.purchase.dto.PurchaseAmountsRequest.Item(scenario.participationId(kimId, recruitment),
						0))));

		purchaseService.confirm(hostId, recruitment);

		assertThat(scenario.resolutions(leeId, recruitment)).isEmpty();
		assertThat(scenario.resolutions(parkId, recruitment)).containsExactly("RETURN:NOT_PURCHASED");
		assertThat(scenario.resolutions(kimId, recruitment)).containsExactly("RETURN:ZERO_AMOUNT");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isEqualTo(1);

		paymentService.confirmPickup(leeId, recruitment);

		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("CAPTURE");
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME", "EARN");
	}

	// ── 수령 확인과 적립 ──

	// A7 최초 수령에서 예약 확정과 담당자 1P 적립을 같은 트랜잭션에 기록한다. 중복 수령은 409이며 포인트가 바뀌지 않는다.
	@Test
	void capturesAndEarnsOnFirstReceiptOnly() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		scenario.order(parkId, recruitment);
		scenario.pay(leeId, recruitment);
		scenario.pay(parkId, recruitment);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 3000, parkId, 3000));
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 1));

		paymentService.confirmPickup(leeId, recruitment);

		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("CAPTURE");
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 0));
		assertThat(contributionPointService.getMine(hostId)).isEqualTo(new ContributionPointResponse(6, 0));
		List<Map<String, Object>> before = scenario.pointRows();

		assertError(() -> paymentService.confirmPickup(leeId, recruitment), ErrorCode.PICKUP_ALREADY_CONFIRMED);
		assertThat(scenario.pointRows()).isEqualTo(before);

		// 서로 다른 참여자의 수령은 각각 적립된다(거래당 1회).
		paymentService.confirmPickup(parkId, recruitment);
		assertThat(contributionPointService.getMine(hostId)).isEqualTo(new ContributionPointResponse(7, 0));
	}

	// 환불 실패 보류(REFUND_INCOMPLETE)에서도 A7이 수령을 기록하면 확정·적립한다.
	@Test
	void earnsWhenReceiptIsAcceptedDuringRefundFailureHold() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		gateway.partialCancelable(PointScenario.paymentKey(leeId, recruitment), false);
		scenario.pay(leeId, recruitment);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 2000));

		MyPaymentResponse mine = paymentService.confirmPickup(leeId, recruitment);

		assertThat(mine.settlement().holdReason()).isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("CAPTURE");
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME", "EARN");
	}

	// 미수령 신고와 담당자의 모집 완료만으로는 포인트가 바뀌지 않는다. 원본 예약이 없는 참여(배포 전)는 수령만 반영하고 계정도 만들지 않는다.
	@Test
	void ignoresIssueReportCompletionAndParticipationWithoutReservation() {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		scenario.order(parkId, recruitment);
		scenario.pay(leeId, recruitment);
		scenario.pay(parkId, recruitment);
		// park의 참여를 포인트 배포 전에 생긴 참여처럼 만든다.
		jdbcTemplate.update("DELETE FROM point_ledger WHERE account_member_id = ? ORDER BY id DESC", parkId);
		jdbcTemplate.update("DELETE FROM point_account WHERE member_id = ?", parkId);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 3000, parkId, 3000));
		List<Map<String, Object>> before = scenario.pointRows();

		paymentService.reportPickupIssue(leeId, recruitment, "못 받았어요");
		CLOCK.set(NOW.plus(Duration.ofHours(12)));
		purchaseService.complete(hostId, recruitment);
		paymentService.confirmPickup(parkId, recruitment);

		assertThat(scenario.pointRows()).isEqualTo(before);
		assertThat(scenario.count("point_account")).isEqualTo(1);
		assertThat(jdbcTemplate.queryForObject("""
				SELECT s.received_at IS NOT NULL FROM settlement s JOIN payment p ON p.id = s.payment_id
				WHERE p.member_id = ?""", Boolean.class, parkId)).isTrue();
	}

	// ── 7일 만료 ──

	// 7일 직전의 A7은 확정·적립하고, 정각과 이후의 A7은 수령·정산만 반영하며 포인트는 만료 반환한다.
	@Test
	void appliesSevenDayBoundaryOnReceipt() {
		long recruitment = scenario.recruitment(hostId);
		for (long member : List.of(leeId, parkId, kimId)) {
			scenario.order(member, recruitment);
			scenario.pay(member, recruitment);
		}
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 3000, parkId, 3000, kimId, 3000));

		CLOCK.set(EXPIRY.minusNanos(1000));
		paymentService.confirmPickup(leeId, recruitment);
		CLOCK.set(EXPIRY);
		MyPaymentResponse onTime = paymentService.confirmPickup(parkId, recruitment);
		CLOCK.set(EXPIRY.plusSeconds(3600));
		purchaseService.complete(hostId, recruitment);
		MyPaymentResponse late = paymentService.confirmPickup(kimId, recruitment);

		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("CAPTURE");
		assertThat(scenario.resolutions(parkId, recruitment)).containsExactly("RETURN:EXPIRED");
		assertThat(scenario.resolutions(kimId, recruitment)).containsExactly("RETURN:EXPIRED");
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME", "EARN");
		assertThat(onTime.settlement().status()).isEqualTo(SettlementStatus.RELEASED);
		assertThat(onTime.settlement().receivedAt()).isEqualTo(EXPIRY);
		assertThat(late.settlement().status()).isEqualTo(SettlementStatus.RELEASED);
		assertThat(contributionPointService.getMine(parkId)).isEqualTo(new ContributionPointResponse(5, 0));
	}

	// 배치 없이: 5개 예약으로 0P가 된 뒤 7일이 지나면 조회가 DB를 바꾸지 않고 5P를 보여 주고, 다른 모집의 첫 주문이 만료 반환을
	// 기록한 뒤 1P를 실제 예약한다. 마감 연장과 복귀 시각 변경은 만료 시각을 바꾸지 않는다.
	@Test
	void returnsExpiredReservationsWithoutBatch() {
		List<Long> recruitments = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			long recruitment = scenario.recruitment(hostId);
			recruitments.add(recruitment);
			scenario.order(leeId, recruitment);
		}
		List<Object> expiries = jdbcTemplate.queryForList("SELECT expires_at FROM point_ledger WHERE kind = 'RESERVE'",
				Object.class);
		CLOCK.set(NOW.plus(Duration.ofMinutes(10)));
		recruitmentService.update(hostId, recruitments.getFirst(), new com.miri.backend.recruitment.dto.RecruitmentRequest(
				"연장", OrderTestData.CAFE, "장소", java.time.OffsetDateTime.parse("2026-12-10T09:00:00+09:00"),
				java.time.OffsetDateTime.parse("2026-12-10T09:30:00+09:00"), 30));
		assertThat(jdbcTemplate.queryForList("SELECT expires_at FROM point_ledger WHERE kind = 'RESERVE'", Object.class))
				.isEqualTo(expiries);

		CLOCK.set(EXPIRY.minusNanos(1000));
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(0, 5));
		CLOCK.set(EXPIRY);
		List<Map<String, Object>> before = scenario.pointRows();
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(5, 0));
		assertThat(scenario.pointRows()).isEqualTo(before);

		long next = scenario.recruitment(hostId);
		scenario.order(leeId, next);

		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RESERVE", "RESERVE", "RESERVE",
				"RESERVE", "RETURN:EXPIRED", "RETURN:EXPIRED", "RETURN:EXPIRED", "RETURN:EXPIRED", "RETURN:EXPIRED",
				"RESERVE");
		assertThat(scenario.storedBalance(leeId)).isEqualTo(4);
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(4, 1));
	}

	// 마감을 매일 연장하면 최초 예약의 7일이 모집 중에 지날 수 있다(설계 §7.1). 그 뒤 기존 주문 수정·결제는 다시 예약하지 않고,
	// 철회는 만료 사유로 한 번만 반환한다. 모집 취소도 만료된 예약은 만료 사유로 반환한다.
	@Test
	void recordsExpiredReasonForOrdersOutlivingReservation() {
		long extended = scenario.recruitment(hostId);
		long cancelled = scenario.recruitment(hostId);
		scenario.order(leeId, extended);
		scenario.order(parkId, extended);
		scenario.order(parkId, cancelled);
		// 마감 전에 20시간마다 23시간 뒤로 연장한다. 마지막 연장 뒤 마감은 최초 예약 후 7일보다 늦다.
		for (int i = 0; i <= 8; i++) {
			CLOCK.set(NOW.plus(Duration.ofMinutes(10)).plus(Duration.ofHours(20L * i)));
			extendDeadline(extended);
		}
		CLOCK.set(EXPIRY);

		scenario.order(leeId, extended, 2);
		scenario.pay(leeId, extended);
		paymentService.cancelMine(leeId, extended);
		participationService.withdraw(leeId, extended);
		recruitmentService.cancel(hostId, cancelled, new CancelRequest("취소", null));

		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RETURN:EXPIRED");
		assertThat(scenario.resolutions(parkId, cancelled)).containsExactly("RETURN:EXPIRED");
		// park의 다른 모집 예약도 같은 계정 잠금에서 만료 반환됐다(그 모집글 행은 잠그지 않는다).
		assertThat(scenario.resolutions(parkId, extended)).containsExactly("RETURN:EXPIRED");
		assertThat(contributionPointService.getMine(parkId)).isEqualTo(new ContributionPointResponse(5, 0));
	}

	// ── 동시성 ──

	// 잔액 1P에서 서로 다른 모집의 신규 참여가 동시에 와도 하나만 성공하고 잔액은 음수가 되지 않는다.
	@Test
	void allowsOnlyOneConcurrentReservationForLastPoint() throws Exception {
		for (int i = 0; i < 4; i++) {
			scenario.order(leeId, scenario.recruitment(hostId));
		}
		long first = scenario.recruitment(hostId);
		long second = scenario.recruitment(hostId);

		List<Object> results = concurrently(() -> {
			scenario.order(leeId, first);
			return "ok";
		}, () -> {
			scenario.order(leeId, second);
			return "ok";
		});

		assertThat(results).containsExactlyInAnyOrder("ok", ErrorCode.INSUFFICIENT_CONTRIBUTION_POINTS);
		assertThat(scenario.storedBalance(leeId)).isZero();
		assertThat(scenario.count("participation")).isEqualTo(5);
	}

	// 처음 포인트를 쓰는 회원의 동시 요청도 초기 지급은 한 번이다. 서로 다른 신규 회원의 동시 초기화는 교착 없이 끝난다.
	@Test
	void grantsWelcomeOnceUnderConcurrentFirstWrites() throws Exception {
		long first = scenario.recruitment(hostId);
		long second = scenario.recruitment(hostId);
		long third = scenario.recruitment(hostId);
		long fourth = scenario.recruitment(hostId);

		List<Object> results = concurrently(() -> {
			scenario.order(leeId, first);
			return "ok";
		}, () -> {
			scenario.order(leeId, second);
			return "ok";
		}, () -> {
			scenario.order(parkId, third);
			return "ok";
		}, () -> {
			scenario.order(kimId, fourth);
			return "ok";
		});

		assertThat(results).containsOnly("ok");
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE", "RESERVE");
		assertThat(scenario.storedBalance(leeId)).isEqualTo(3);
		assertThat(scenario.ledger(parkId)).containsExactly("WELCOME", "RESERVE");
		assertThat(scenario.ledger(kimId)).containsExactly("WELCOME", "RESERVE");
	}

	// 7일 정각에 같은 참여자의 A7(모집 A)과 다른 모집 B의 첫 주문(만료 정리)이 동시에 와도 A 예약의 종료는 한 번이고 적립은 없다.
	@Test
	void resolvesExpiredReservationOnceWhenReceiptRacesOtherRecruitmentOrder() throws Exception {
		long recruitment = scenario.recruitment(hostId);
		scenario.order(leeId, recruitment);
		scenario.pay(leeId, recruitment);
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 3000));
		CLOCK.set(EXPIRY);
		long other = scenario.recruitment(parkId);

		List<Object> results = concurrently(() -> paymentService.confirmPickup(leeId, recruitment), () -> {
			scenario.order(leeId, other);
			return "ok";
		});

		assertThat(results).doesNotHaveAnyElementsOfTypes(ErrorCode.class);
		assertThat(scenario.resolutions(leeId, recruitment)).containsExactly("RETURN:EXPIRED");
		assertThat(scenario.ledger(hostId)).doesNotContain("EARN");
		assertThat(scenario.resolutions(leeId, other)).isEmpty();
	}

	// 기한 전 A7과 같은 참여자의 다른 모집 주문, 다른 참여자의 A7이 동시에 와도 확정·적립은 거래당 한 번이고 교착이 없다.
	@Test
	void capturesOnceUnderConcurrentReceiptsAndOrders() throws Exception {
		long recruitment = scenario.recruitment(hostId);
		for (long member : List.of(leeId, parkId)) {
			scenario.order(member, recruitment);
			scenario.pay(member, recruitment);
		}
		scenario.confirmPurchase(hostId, recruitment, Map.of(leeId, 3000, parkId, 3000));
		CLOCK.set(NOW.plus(Duration.ofDays(1)));
		long other = scenario.recruitment(kimId);

		List<Object> results = concurrently(() -> paymentService.confirmPickup(leeId, recruitment),
				() -> paymentService.confirmPickup(leeId, recruitment),
				() -> paymentService.confirmPickup(parkId, recruitment), () -> {
					scenario.order(leeId, other);
					return "ok";
				});

		assertThat(results).filteredOn(ErrorCode.PICKUP_ALREADY_CONFIRMED::equals).hasSize(1);
		assertThat(results).filteredOn(ErrorCode.class::isInstance).hasSize(1);
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME", "EARN", "EARN");
		assertThat(contributionPointService.getMine(leeId)).isEqualTo(new ContributionPointResponse(3, 1));
	}

	// ── helpers ──

	/** 지금부터 23시간 뒤로 마감을 연장한다(마감 상한은 수정 시각 + 24시간). */
	private void extendDeadline(long recruitmentId) {
		java.time.OffsetDateTime deadline = java.time.OffsetDateTime.ofInstant(CLOCK.instant().plus(Duration.ofHours(23)),
				java.time.ZoneOffset.ofHours(9));
		recruitmentService.update(hostId, recruitmentId, new com.miri.backend.recruitment.dto.RecruitmentRequest("결제 모집",
				OrderTestData.CAFE, "장소", deadline, deadline.plusMinutes(30), 30));
	}

	/** 요청들을 동시에 출발시키고 결과(성공 응답 또는 오류 코드)를 순서대로 돌려준다. */
	private List<Object> concurrently(Callable<?>... calls) throws Exception {
		CountDownLatch start = new CountDownLatch(1);
		List<Future<Object>> futures = new ArrayList<>();
		for (Callable<?> call : calls) {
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
			results.add(future.get(60, TimeUnit.SECONDS));
		}
		return results;
	}

	private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
	}

}
