package com.miri.backend.purchase;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
 * 구매 요청이 모집글 행 잠금으로 직렬화되는지 확인한다(구매 정책 10장). 뒤의 요청은 앞의 결과를 보고 조건을 다시 검사한다.
 * 경쟁 상황마다 두 잠금 획득 순서를 {@link RecruitmentLockSupport#runInLockOrder}로 고정해 둘 다 재현하고, 각 순서의
 * 요청 결과와 최종 DB 상태를 대조한다(Task 6-3). 고정 sleep을 쓰지 않는다.
 *
 * <pre>
 * 담당자 host: 크로플 1 / lee: 크로플 2 / park: 크로플 2
 * </pre>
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

	// ── 구매 시작·취소 ──

	// 시작이 먼저면 기록 없는 PURCHASING 취소로 둘 다 성공하고 시작 시각이 남는다. 취소가 먼저면 시작은 409다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesStartAndCancel(boolean startFirst) throws Exception {
		recruitmentService.close(hostId, recruitmentId);

		List<Optional<ErrorCode>> results = race(startFirst, () -> purchaseService.start(hostId, recruitmentId),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CANCELLED");
		assertThat(results.get(0)).isEqualTo(startFirst ? Optional.empty() : Optional.of(ErrorCode.RECRUITMENT_NOT_CLOSED));
		assertThat(purchaseStarted()).isEqualTo(startFirst);
	}

	// 수량 기록이 먼저면 취소는 기록된 구매를 보고 409다. 취소가 먼저면 기록은 409이고 수량은 미확인으로 남는다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesPurchaseRecordAndCancel(boolean recordFirst) throws Exception {
		startPurchase();

		List<Optional<ErrorCode>> results = race(recordFirst,
				() -> purchaseService.recordItems(hostId, recruitmentId, items(hostItem, 1, null)),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		if (recordFirst) {
			assertThat(results).containsExactly(Optional.empty(), Optional.of(ErrorCode.PURCHASE_RECORDED));
			assertThat(status()).isEqualTo("PURCHASING");
			assertThat(actual(hostItem)).isEqualTo(1);
		}
		else {
			assertThat(results).containsExactly(Optional.of(ErrorCode.PURCHASE_NOT_IN_PROGRESS), Optional.empty());
			assertThat(status()).isEqualTo("CANCELLED");
			assertThat(actual(hostItem)).isNull();
		}
	}

	// 일괄 반영이 먼저면 예외 기록도 성공한다. 예외 기록이 먼저면 overwrite 없는 일괄 반영은 409다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesApplyAllAndExceptionRecord(boolean applyFirst) throws Exception {
		startPurchase();

		List<Optional<ErrorCode>> results = race(applyFirst,
				() -> purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false)),
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")));

		assertThat(results.get(1)).isEmpty();
		assertThat(actual(leeItem)).isEqualTo(1);
		assertThat(results.get(0)).isEqualTo(applyFirst ? Optional.empty() : Optional.of(ErrorCode.PURCHASE_EXCEPTIONS_EXIST));
		assertThat(actual(parkItem)).isEqualTo(applyFirst ? 2 : null);
	}

	// 서로 다른 참여의 품목 기록은 어느 순서든 모두 반영되고, 참여별 금액 상태가 각자 맞다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void keepsBothRecordsOfDifferentParticipations(boolean leeFirst) throws Exception {
		startPurchase();
		jdbcTemplate.update("UPDATE participation p JOIN order_item i ON i.participation_id = p.id "
				+ "SET p.requested_amount = 3000 WHERE i.id IN (?, ?)", leeItem, parkItem);

		List<Optional<ErrorCode>> results = race(leeFirst,
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")),
				() -> purchaseService.recordItems(hostId, recruitmentId, items(parkItem, 0, "품절")));

		assertThat(results).containsOnly(Optional.empty());
		assertThat(actual(leeItem)).isEqualTo(1);
		assertThat(actual(parkItem)).isZero();
		// park는 전량 미구매가 되어 금액이 초기화되고, lee는 재확인이 필요하다.
		assertThat(amountState(leeItem)).isEqualTo("3000/1");
		assertThat(amountState(parkItem)).isEqualTo("null/0");
	}

	// ── 구매 확정 ──

	// 수량 변경이 먼저면 재확인이 생겨 확정은 409다. 확정이 먼저면 수량 변경은 409이고 확정 당시 수량이 남는다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesPurchaseRecordAndConfirm(boolean recordFirst) throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = race(recordFirst,
				() -> purchaseService.recordItems(hostId, recruitmentId, items(leeItem, 1, "품절")),
				() -> purchaseService.confirm(hostId, recruitmentId));

		if (recordFirst) {
			assertThat(results).containsExactly(Optional.empty(), Optional.of(ErrorCode.AMOUNT_RECHECK_REQUIRED));
			assertThat(status()).isEqualTo("PURCHASING");
			assertThat(actual(leeItem)).isEqualTo(1);
			assertThat(amountState(leeItem)).isEqualTo("5500/1");
		}
		else {
			assertThat(results).containsExactly(Optional.of(ErrorCode.PURCHASE_NOT_IN_PROGRESS), Optional.empty());
			assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
			assertThat(actual(leeItem)).isEqualTo(2);
			assertThat(amountState(leeItem)).isEqualTo("5500/0");
		}
	}

	// 수동 금액 저장이 먼저면 확정은 저장된 수동 금액을 확정 금액으로 쓴다. 확정이 먼저면 자동 계산 금액(6000)이 확정되고
	// 뒤늦은 금액 저장은 409다. 어느 순서든 확정 금액은 한쪽 결과만 반영한다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void confirmsEitherSavedManualAmountOrAutoAmount(boolean amountFirst) throws Exception {
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));

		List<Optional<ErrorCode>> results = race(amountFirst,
				() -> purchaseService.saveAmounts(hostId, recruitmentId, amounts(participationOf(parkItem), 5000)),
				() -> purchaseService.confirm(hostId, recruitmentId));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
		assertThat(amountState(leeItem)).isEqualTo("6000/0");
		if (amountFirst) {
			assertThat(results.get(0)).isEmpty();
			assertThat(amountState(parkItem)).isEqualTo("5000/0");
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
			assertThat(amountState(parkItem)).isEqualTo("6000/0");
		}
	}

	// 확정 준비가 끝난 상태의 일괄 반영은 수량을 바꾸지 않으므로 먼저 와도 확정이 성공한다. 확정이 먼저면 일괄 반영은 409다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesApplyAllAndConfirmWhenReady(boolean applyFirst) throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = race(applyFirst,
				() -> purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false)),
				() -> purchaseService.confirm(hostId, recruitmentId));

		assertThat(results.get(1)).isEmpty();
		assertThat(results.get(0)).isEqualTo(applyFirst ? Optional.empty() : Optional.of(ErrorCode.PURCHASE_NOT_IN_PROGRESS));
		assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
		assertThat(amountState(leeItem)).isEqualTo("5500/0");
	}

	// 수량 미확인 상태에서 금액을 먼저 입력했다면, 일괄 반영이 먼저일 때 수량이 바뀌어 재확인이 생긴다.
	// 확정이 먼저면 미확인 품목 때문에 409다. 두 순서 모두 확정되지 않는다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesApplyAllAndConfirmWithAmountsBeforeQuantities(boolean applyFirst) throws Exception {
		startPurchase();
		purchaseService.saveAmounts(hostId, recruitmentId,
				new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participationOf(leeItem), 6000),
						new PurchaseAmountsRequest.Item(participationOf(parkItem), 6000))));

		List<Optional<ErrorCode>> results = race(applyFirst,
				() -> purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false)),
				() -> purchaseService.confirm(hostId, recruitmentId));

		assertThat(results.get(0)).isEmpty();
		assertThat(results.get(1)).contains(
				applyFirst ? ErrorCode.AMOUNT_RECHECK_REQUIRED : ErrorCode.ACTUAL_QUANTITY_UNCONFIRMED);
		assertThat(status()).isEqualTo("PURCHASING");
		assertThat(amountState(leeItem)).isEqualTo("6000/1");
	}

	// 확정 조건(실제 구매 1 이상)과 취소 조건(기록된 구매 없음)은 함께 성립하지 않는다. 어느 순서든 확정만 성공한다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void confirmsOnlyOneOfConfirmAndCancel(boolean confirmFirst) throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = race(confirmFirst, () -> purchaseService.confirm(hostId, recruitmentId),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results.get(0)).isEmpty();
		assertThat(results.get(1)).contains(
				confirmFirst ? ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED : ErrorCode.PURCHASE_RECORDED);
		assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
	}

	// 실제 수량이 전부 0이면 확정은 어느 순서든 409이고 취소만 성공한다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void cancelsOnlyWhenNothingPurchased(boolean confirmFirst) throws Exception {
		startPurchase();
		purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(List.of(
				new PurchaseItemsRequest.Item(hostItem, 0, "품절"), new PurchaseItemsRequest.Item(leeItem, 0, "품절"),
				new PurchaseItemsRequest.Item(parkItem, 0, "품절"))));

		List<Optional<ErrorCode>> results = race(confirmFirst, () -> purchaseService.confirm(hostId, recruitmentId),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true)));

		assertThat(results.get(0)).contains(
				confirmFirst ? ErrorCode.NOTHING_PURCHASED : ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CANCELLED");
	}

	// ── 픽업 완료 ──

	// 확정이 먼저면 둘 다 성공하고 시각 순서가 맞다. 완료가 먼저면 완료는 409이고 확정만 남는다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesConfirmAndComplete(boolean confirmFirst) throws Exception {
		readyToConfirm();

		List<Optional<ErrorCode>> results = race(confirmFirst, () -> purchaseService.confirm(hostId, recruitmentId),
				() -> purchaseService.complete(hostId, recruitmentId));

		assertThat(results.get(0)).isEmpty();
		if (confirmFirst) {
			assertThat(results.get(1)).isEmpty();
			assertThat(status()).isEqualTo("COMPLETED");
			assertThat(jdbcTemplate.queryForObject("SELECT purchase_started_at <= confirmed_at AND confirmed_at <= "
					+ "completed_at FROM recruitment WHERE id = ?", Boolean.class, recruitmentId)).isTrue();
		}
		else {
			assertThat(results.get(1)).contains(ErrorCode.PURCHASE_NOT_CONFIRMED);
			assertThat(status()).isEqualTo("PURCHASE_CONFIRMED");
		}
	}

	// 같은 전이를 두 번 보내면 먼저 잠근 요청만 성공한다. 두 요청이 같으므로 한 순서로 충분하다.
	@ParameterizedTest
	@ValueSource(strings = { "start", "confirm", "complete" })
	void acceptsOnlyFirstOfDuplicateTransitions(String action) throws Exception {
		Callable<?> call;
		ErrorCode rejected;
		String finalStatus;
		switch (action) {
			case "start" -> {
				recruitmentService.close(hostId, recruitmentId);
				call = () -> purchaseService.start(hostId, recruitmentId);
				rejected = ErrorCode.RECRUITMENT_NOT_CLOSED;
				finalStatus = "PURCHASING";
			}
			case "confirm" -> {
				readyToConfirm();
				call = () -> purchaseService.confirm(hostId, recruitmentId);
				rejected = ErrorCode.PURCHASE_NOT_IN_PROGRESS;
				finalStatus = "PURCHASE_CONFIRMED";
			}
			default -> {
				readyToConfirm();
				purchaseService.confirm(hostId, recruitmentId);
				call = () -> purchaseService.complete(hostId, recruitmentId);
				rejected = ErrorCode.PURCHASE_NOT_CONFIRMED;
				finalStatus = "COMPLETED";
			}
		}

		List<Optional<ErrorCode>> results = race(true, call, call);

		assertThat(results).containsExactly(Optional.empty(), Optional.of(rejected));
		assertThat(status()).isEqualTo(finalStatus);
	}

	// 잠금을 기다리는 동안 마감 시각이 지나면 잠금 뒤의 시각으로 판정한다. 시간 마감된 모집이므로 구매 시작이 성공한다.
	@Test
	void judgesPurchaseStartByTimeAfterAcquiringLock() throws Exception {
		RecruitmentLockSupport.HeldLock held = RecruitmentLockSupport.holdLock(executor,
				new TransactionTemplate(transactionManager), recruitmentRepository, recruitmentId);
		RecruitmentLockSupport.TrackedRequest<?> waiting = RecruitmentLockSupport.submitTracked(executor,
				new TransactionTemplate(transactionManager), () -> purchaseService.start(hostId, recruitmentId));
		RecruitmentLockSupport.awaitLockWait(mysql, waiting, recruitmentId);

		CLOCK.set(DEADLINE.toInstant().plusSeconds(60));
		held.release();

		waiting.get(30, TimeUnit.SECONDS);
		assertThat(status()).isEqualTo("PURCHASING");
		assertThat(jdbcTemplate.queryForObject("SELECT closed_at = deadline_at FROM recruitment WHERE id = ?",
				Boolean.class, recruitmentId)).isTrue();
	}

	// ── helpers ──

	/** 왼쪽·오른쪽 요청의 결과를 그 순서로 돌려준다. leftFirst가 잠금 획득 순서를 정한다. */
	private List<Optional<ErrorCode>> race(boolean leftFirst, Callable<?> left, Callable<?> right) throws Exception {
		Callable<Optional<ErrorCode>> leftAttempt = () -> attempt(left);
		Callable<Optional<ErrorCode>> rightAttempt = () -> attempt(right);
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
		if (leftFirst) {
			return RecruitmentLockSupport.runInLockOrder(executor, transactionTemplate, mysql, recruitmentId, leftAttempt,
					rightAttempt);
		}
		List<Optional<ErrorCode>> reversed = RecruitmentLockSupport.runInLockOrder(executor, transactionTemplate, mysql,
				recruitmentId, rightAttempt, leftAttempt);
		return List.of(reversed.get(1), reversed.get(0));
	}

	private static Optional<ErrorCode> attempt(Callable<?> call) throws Exception {
		try {
			call.call();
			return Optional.empty();
		}
		catch (BusinessException exception) {
			return Optional.of(exception.getErrorCode());
		}
	}

	/** 모두 정상 구매로 기록하고 두 참여자의 요청 금액을 자동 계산 금액(6000)과 다른 수동 금액(5500)으로 고친 상태. */
	private void readyToConfirm() {
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		purchaseService.saveAmounts(hostId, recruitmentId,
				new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participationOf(leeItem), 5500),
						new PurchaseAmountsRequest.Item(participationOf(parkItem), 5500))));
	}

	private void startPurchase() {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	private static PurchaseAmountsRequest amounts(long participationId, int amount) {
		return new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participationId, amount)));
	}

	private long participationOf(long itemId) {
		return jdbcTemplate.queryForObject("SELECT participation_id FROM order_item WHERE id = ?", Long.class, itemId);
	}

	private long order(long memberId, int quantity) {
		return participationService.replaceMyOrder(memberId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), quantity)))).items().getFirst()
				.orderItemId();
	}

	private static PurchaseItemsRequest items(long orderItemId, int actualQuantity, @Nullable String reason) {
		return new PurchaseItemsRequest(List.of(new PurchaseItemsRequest.Item(orderItemId, actualQuantity, reason)));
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
