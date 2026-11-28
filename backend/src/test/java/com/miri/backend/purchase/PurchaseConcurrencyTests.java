package com.miri.backend.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.RecruitmentLockSupport;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 구매 요청이 모집글 행 잠금으로 직렬화되는지 확인한다(구매 정책 10장). 뒤의 요청은 앞의 결과를 보고 조건을 다시 검사하므로,
 * 처리 순서에 따라 둘 다 성공하거나 하나만 성공한다. 어느 순서든 결과가 정책과 맞아야 한다.
 * 고정 sleep 없이 배리어와 MySQL 잠금 대기 상태로 순서를 맞춘다. 처리 순서별 집중 검증은 Task 6-3에서 한다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class PurchaseConcurrencyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private RecruitmentRepository recruitmentRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MySQLContainer mysql;

	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	private RecruitmentFixture fixture;

	private long hostId;

	private long recruitmentId;

	private long hostItem;

	private long leeItem;

	private long parkItem;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		long leeId = fixture.member("lee@example.com", "lee");
		long parkId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, new RecruitmentRequest("제목", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 10)).recruitmentId();
		hostItem = order(hostId, 1);
		leeItem = order(leeId, 2);
		parkItem = order(parkId, 2);
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// 시작이 먼저면 기록 없는 PURCHASING 취소로 둘 다 성공한다. 취소가 먼저면 시작은 409다. 최종 상태는 항상 CANCELLED다.
	@RepeatedTest(3)
	void serializesStartAndCancel() throws Exception {
		recruitmentService.close(hostId, recruitmentId);

		List<Optional<ErrorCode>> results = runTogether(() -> purchaseService.start(hostId, recruitmentId),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CANCELLED");
		results.get(0).ifPresent(code -> assertThat(code).isEqualTo(ErrorCode.RECRUITMENT_NOT_CLOSED));
		assertThat(purchaseStarted()).isEqualTo(results.get(0).isEmpty());
	}

	@RepeatedTest(3)
	void startsPurchaseOnceForDoubleSubmit() throws Exception {
		recruitmentService.close(hostId, recruitmentId);

		List<Optional<ErrorCode>> results = runTogether(() -> purchaseService.start(hostId, recruitmentId),
				() -> purchaseService.start(hostId, recruitmentId));

		assertThat(results).filteredOn(Optional::isEmpty).hasSize(1);
		assertThat(results).filteredOn(Optional::isPresent).containsExactly(Optional.of(ErrorCode.RECRUITMENT_NOT_CLOSED));
		assertThat(status()).isEqualTo("PURCHASING");
	}

	// 확정 조건 재검사: 저장이 먼저면 취소는 기록된 구매를 보고 409다. 취소가 먼저면 저장은 409다. 하나만 성공한다.
	@RepeatedTest(3)
	void serializesPurchaseRecordAndCancel() throws Exception {
		startPurchase();

		List<Optional<ErrorCode>> results = runTogether(
				() -> purchaseService.recordItems(hostId, recruitmentId, items(hostItem, 1, null)),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results).filteredOn(Optional::isEmpty).hasSize(1);
		if (results.get(0).isEmpty()) {
			assertThat(results.get(1)).contains(ErrorCode.PURCHASE_RECORDED);
			assertThat(status()).isEqualTo("PURCHASING");
			assertThat(actual(hostItem)).isEqualTo(1);
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
			assertThat(status()).isEqualTo("CANCELLED");
			assertThat(actual(hostItem)).isNull();
		}
	}

	// 일괄 반영이 먼저면 예외 저장도 성공한다. 예외 저장이 먼저면 overwrite 없는 일괄 반영은 409다. 예외 결과는 항상 남는다.
	@RepeatedTest(3)
	void serializesApplyAllAndExceptionRecord() throws Exception {
		startPurchase();

		List<Optional<ErrorCode>> results = runTogether(
				() -> purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false)),
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")));

		assertThat(results.get(1)).isEmpty();
		assertThat(actual(leeItem)).isEqualTo(1);
		if (results.get(0).isEmpty()) {
			assertThat(actual(parkItem)).isEqualTo(2);
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.PURCHASE_EXCEPTIONS_EXIST);
			assertThat(actual(parkItem)).isNull();
		}
	}

	// 서로 다른 품목의 동시 저장은 순서대로 모두 반영된다. 뒤의 요청이 앞의 결과를 덮지 않는다.
	@RepeatedTest(3)
	void keepsBothConcurrentRecordsOfDifferentItems() throws Exception {
		startPurchase();
		jdbcTemplate.update("UPDATE participation p JOIN order_item i ON i.participation_id = p.id "
				+ "SET p.requested_amount = 3000 WHERE i.id IN (?, ?)", leeItem, parkItem);

		List<Optional<ErrorCode>> results = runTogether(
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")),
				() -> purchaseService.recordItems(hostId, recruitmentId, items(parkItem, 0, "품절")));

		assertThat(results).allMatch(Optional::isEmpty);
		assertThat(actual(leeItem)).isEqualTo(1);
		assertThat(actual(parkItem)).isZero();
		// park는 전량 미구매가 되어 금액이 초기화되고, lee는 재확인이 필요하다.
		assertThat(amountState(leeItem)).isEqualTo("3000/1");
		assertThat(amountState(parkItem)).isEqualTo("null/0");
	}

	// 잠금을 기다리는 동안 마감 시각이 지나면 잠금 뒤의 시각으로 판정한다. 시간 마감된 모집이므로 구매 시작이 성공한다.
	@Test
	void judgesPurchaseStartByTimeAfterAcquiringLock() throws Exception {
		RecruitmentLockSupport.HeldLock held = RecruitmentLockSupport.holdLock(executor,
				new TransactionTemplate(transactionManager), recruitmentRepository, recruitmentId);
		Future<?> waiting = executor.submit(() -> purchaseService.start(hostId, recruitmentId));
		RecruitmentLockSupport.awaitLockWait(mysql, waiting);

		CLOCK.set(DEADLINE.toInstant().plusSeconds(60));
		held.release();

		waiting.get(30, TimeUnit.SECONDS);
		assertThat(status()).isEqualTo("PURCHASING");
		assertThat(jdbcTemplate.queryForObject("SELECT closed_at = deadline_at FROM recruitment WHERE id = ?",
				Boolean.class, recruitmentId)).isTrue();
	}

	// ── 구매 확정·픽업 완료 (Task 6-2b 기본 검증) ──

	// 확정이 먼저면 수량 저장은 409다. 저장이 먼저면 금액 재확인이 생겨 확정은 409다. 하나만 성공한다.
	@RepeatedTest(3)
	void serializesConfirmAndPurchaseRecord() throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = runTogether(() -> purchaseService.confirm(hostId, recruitmentId),
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")));

		assertThat(results).filteredOn(Optional::isEmpty).hasSize(1);
		if (results.get(0).isEmpty()) {
			assertThat(results.get(1)).contains(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
			assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
			assertThat(actual(leeItem)).isEqualTo(2);
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.AMOUNT_RECHECK_REQUIRED);
			assertThat(status()).isEqualTo("PURCHASING");
			assertThat(actual(leeItem)).isEqualTo(1);
		}
	}

	// 금액 저장이 먼저면 확정은 바뀐 상태로 조건을 다시 검사해 성공한다. 확정이 먼저면 금액 누락으로 409이고 금액 저장은 성공한다.
	@RepeatedTest(3)
	void rechecksConfirmationAfterConcurrentAmountSave() throws Exception {
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		purchaseService.saveAmounts(hostId, recruitmentId, amounts(participationOf(leeItem), 6000));

		List<Optional<ErrorCode>> results = runTogether(() -> purchaseService.confirm(hostId, recruitmentId),
				() -> purchaseService.saveAmounts(hostId, recruitmentId, amounts(participationOf(parkItem), 6000)));

		if (results.get(0).isEmpty()) {
			assertThat(results.get(1)).isEmpty();
			assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.REQUESTED_AMOUNT_MISSING);
			assertThat(results.get(1)).isEmpty();
			assertThat(status()).isEqualTo("PURCHASING");
		}
		assertThat(amountState(parkItem)).isEqualTo("6000/0");
	}

	// 확정 조건(실제 구매 1 이상)과 취소 조건(기록된 구매 없음)은 함께 성립하지 않으므로 확정만 성공한다.
	@RepeatedTest(3)
	void confirmsOnlyOneOfConfirmAndCancel() throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = runTogether(() -> purchaseService.confirm(hostId, recruitmentId),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results.get(0)).isEmpty();
		assertThat(results.get(1).orElseThrow()).isIn(ErrorCode.PURCHASE_RECORDED, ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED);
		assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
	}

	@RepeatedTest(3)
	void confirmsAndCompletesOnceForDoubleSubmit() throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> confirms = runTogether(() -> purchaseService.confirm(hostId, recruitmentId),
				() -> purchaseService.confirm(hostId, recruitmentId));
		assertThat(confirms).filteredOn(Optional::isEmpty).hasSize(1);
		assertThat(confirms).filteredOn(Optional::isPresent).containsExactly(Optional.of(ErrorCode.PURCHASE_NOT_IN_PROGRESS));

		List<Optional<ErrorCode>> completes = runTogether(() -> purchaseService.complete(hostId, recruitmentId),
				() -> purchaseService.complete(hostId, recruitmentId));
		assertThat(completes).filteredOn(Optional::isEmpty).hasSize(1);
		assertThat(completes).filteredOn(Optional::isPresent).containsExactly(Optional.of(ErrorCode.PURCHASE_NOT_CONFIRMED));
		assertThat(status()).isEqualTo("COMPLETED");
		assertThat(jdbcTemplate.queryForObject("SELECT purchase_started_at <= confirmed_at AND confirmed_at <= completed_at "
				+ "FROM recruitment WHERE id = ?", Boolean.class, recruitmentId)).isTrue();
	}

	private void readyToConfirm() {
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		purchaseService.saveAmounts(hostId, recruitmentId,
				new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participationOf(leeItem), 6000),
						new PurchaseAmountsRequest.Item(participationOf(parkItem), 6000))));
	}

	private static PurchaseAmountsRequest amounts(long participationId, int amount) {
		return new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participationId, amount)));
	}

	private long participationOf(long itemId) {
		return jdbcTemplate.queryForObject("SELECT participation_id FROM order_item WHERE id = ?", Long.class, itemId);
	}

	private void startPurchase() {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	private long order(long memberId, int quantity) {
		return participationService.replaceMyOrder(memberId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), quantity)))).items().getFirst()
				.orderItemId();
	}

	private static PurchaseItemsRequest items(long orderItemId, int actualQuantity, @Nullable String reason) {
		return new PurchaseItemsRequest(List.of(new PurchaseItemsRequest.Item(orderItemId, actualQuantity, reason)));
	}

	private List<Optional<ErrorCode>> runTogether(Callable<?> first, Callable<?> second) throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(2);
		Future<Optional<ErrorCode>> firstResult = executor.submit(() -> attempt(barrier, first));
		Future<Optional<ErrorCode>> secondResult = executor.submit(() -> attempt(barrier, second));
		return List.of(firstResult.get(30, TimeUnit.SECONDS), secondResult.get(30, TimeUnit.SECONDS));
	}

	private static Optional<ErrorCode> attempt(CyclicBarrier barrier, Callable<?> call) throws Exception {
		barrier.await(10, TimeUnit.SECONDS);
		try {
			call.call();
			return Optional.empty();
		}
		catch (BusinessException exception) {
			return Optional.of(exception.getErrorCode());
		}
	}

	private String status() {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, recruitmentId);
	}

	private boolean purchaseStarted() {
		return jdbcTemplate.queryForObject("SELECT purchase_started_at IS NOT NULL FROM recruitment WHERE id = ?",
				Boolean.class, recruitmentId);
	}

	private Integer actual(long itemId) {
		return jdbcTemplate.queryForObject("SELECT actual_quantity FROM order_item WHERE id = ?", Integer.class, itemId);
	}

	private String amountState(long itemId) {
		return jdbcTemplate.queryForObject("SELECT CONCAT(COALESCE(p.requested_amount, 'null'), '/', "
				+ "p.amount_recheck_required) FROM participation p JOIN order_item i ON i.participation_id = p.id "
				+ "WHERE i.id = ?", String.class, itemId);
	}

}
