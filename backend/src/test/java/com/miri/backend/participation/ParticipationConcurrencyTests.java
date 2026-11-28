package com.miri.backend.participation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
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
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.RecruitmentLockSupport;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 주문과 모집 변경이 모집글 행 잠금으로 직렬화되는지 확인한다. 어느 순서로 처리되든 정원과 주문 수량 합계가 맞아야 한다.
 * 고정 sleep 없이 배리어와 MySQL 잠금 대기 상태로 순서를 맞춘다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ParticipationConcurrencyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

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

	private final ExecutorService executor = Executors.newFixedThreadPool(10);

	private RecruitmentFixture fixture;

	private long hostId;

	private final List<Long> members = new ArrayList<>();

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		members.clear();
		for (int i = 0; i < 8; i++) {
			members.add(fixture.member("m" + i + "@example.com", "member" + i));
		}
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, recruitment(5)).recruitmentId();
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// 정원 5에 8명이 동시에 1개씩 주문하면 정확히 5명만 성공한다.
	@RepeatedTest(2)
	void neverExceedsCapacityUnderConcurrentOrders() throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(members.size());
		List<Future<Optional<ErrorCode>>> results = new ArrayList<>();
		for (long memberId : members) {
			results.add(executor.submit(() -> attempt(barrier, () -> participationService.replaceMyOrder(memberId,
					recruitmentId, order(101L, 1)))));
		}
		List<Optional<ErrorCode>> outcomes = new ArrayList<>();
		for (Future<Optional<ErrorCode>> result : results) {
			outcomes.add(result.get(60, TimeUnit.SECONDS));
		}

		assertThat(outcomes).filteredOn(Optional::isEmpty).hasSize(5);
		assertThat(outcomes).filteredOn(Optional::isPresent).allMatch(code -> code.get() == ErrorCode.ORDER_QUANTITY_EXCEEDED);
		assertThat(orderedQuantity()).isEqualTo(5);
		assertConsistent();
	}

	// 같은 회원의 첫 주문이 동시에 와도 참여는 하나이고 수량이 두 번 더해지지 않는다.
	@RepeatedTest(2)
	void createsSingleParticipationForDoubleSubmit() throws Exception {
		long memberId = members.getFirst();
		List<Optional<ErrorCode>> results = runTogether(
				() -> participationService.replaceMyOrder(memberId, recruitmentId, order(101L, 2)),
				() -> participationService.replaceMyOrder(memberId, recruitmentId, order(101L, 2)));

		assertThat(results).allMatch(Optional::isEmpty);
		assertThat(count("participation")).isEqualTo(1);
		assertThat(orderedQuantity()).isEqualTo(2);
		assertConsistent();
	}

	// 마감이 먼저면 주문은 409, 주문이 먼저면 둘 다 성공한다.
	@RepeatedTest(3)
	void serializesOrderAndClose() throws Exception {
		List<Optional<ErrorCode>> results = runTogether(
				() -> participationService.replaceMyOrder(members.getFirst(), recruitmentId, order(101L, 2)),
				() -> recruitmentService.close(hostId, recruitmentId));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CLOSED");
		assertThat(orderedQuantity()).isEqualTo(results.get(0).isEmpty() ? 2 : 0);
		results.get(0).ifPresent(code -> assertThat(code).isEqualTo(ErrorCode.RECRUITMENT_NOT_OPEN));
		assertConsistent();
	}

	// 취소는 항상 성공한다. 취소가 먼저면 주문은 409이고 참여가 생기지 않는다.
	@RepeatedTest(3)
	void serializesOrderAndCancel() throws Exception {
		List<Optional<ErrorCode>> results = runTogether(
				() -> participationService.replaceMyOrder(members.getFirst(), recruitmentId, order(101L, 2)),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유")));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CANCELLED");
		assertThat(count("participation")).isEqualTo(results.get(0).isEmpty() ? 1 : 0);
		assertConsistent();
	}

	// 정원 축소와 주문이 겹쳐도 최종 주문 수량은 정원을 넘지 않는다.
	@RepeatedTest(3)
	void keepsQuantityWithinCapacityWhenReducingCapacity() throws Exception {
		participationService.replaceMyOrder(members.getFirst(), recruitmentId, order(101L, 2));

		List<Optional<ErrorCode>> results = runTogether(
				() -> participationService.replaceMyOrder(members.get(1), recruitmentId, order(101L, 2)),
				() -> recruitmentService.update(hostId, recruitmentId, recruitment(3)));

		int max = jdbcTemplate.queryForObject("SELECT max_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitmentId);
		assertThat(orderedQuantity()).isLessThanOrEqualTo(max);
		if (results.get(0).isEmpty()) {
			assertThat(results.get(1)).contains(ErrorCode.MAX_QUANTITY_BELOW_ORDERED);
			assertThat(orderedQuantity()).isEqualTo(4);
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.ORDER_QUANTITY_EXCEEDED);
			assertThat(max).isEqualTo(3);
			assertThat(orderedQuantity()).isEqualTo(2);
		}
		assertConsistent();
	}

	// 잠금을 기다리는 동안 마감 시각이 지나면 잠금 뒤의 시각으로 판정한다. 아무것도 저장하지 않는다.
	@ParameterizedTest
	@ValueSource(strings = { "order", "withdraw" })
	void judgesByTimeAfterAcquiringLock(String action) throws Exception {
		long memberId = members.getFirst();
		participationService.replaceMyOrder(memberId, recruitmentId, order(101L, 1));
		RecruitmentLockSupport.HeldLock held = RecruitmentLockSupport.holdLock(executor, new TransactionTemplate(transactionManager),
				recruitmentRepository, recruitmentId);
		RecruitmentLockSupport.TrackedRequest<?> waiting = RecruitmentLockSupport.submitTracked(executor,
				new TransactionTemplate(transactionManager), () -> {
			if (action.equals("order")) {
				participationService.replaceMyOrder(memberId, recruitmentId, order(101L, 3));
			}
			else {
				participationService.withdraw(memberId, recruitmentId);
			}
			return null;
		});
		RecruitmentLockSupport.awaitLockWait(mysql, waiting, recruitmentId);

		CLOCK.set(DEADLINE.toInstant());
		// 잠금을 쥔 트랜잭션이 정상 종료했는지도 확인한다.
		held.release();

		assertThatThrownBy(() -> waiting.get(30, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class).cause()
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(ErrorCode.RECRUITMENT_NOT_OPEN);
		assertThat(orderedQuantity()).isEqualTo(1);
		assertThat(count("participation")).isEqualTo(1);
		assertConsistent();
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

	private static OrderRequest order(Long menuId, int quantity) {
		return new OrderRequest(List.of(new OrderRequest.Item(menuId, List.of(), quantity)));
	}

	private static RecruitmentRequest recruitment(int max) {
		return new RecruitmentRequest("제목", OrderTestData.CAFE, "장소", DEADLINE, DEADLINE.plusMinutes(30), max);
	}

	private int orderedQuantity() {
		return jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitmentId);
	}

	private String status() {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, recruitmentId);
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	/** I3: 모집의 주문 수량은 품목 수량의 합과 같다. */
	private void assertConsistent() {
		Integer sum = jdbcTemplate.queryForObject("SELECT COALESCE(SUM(i.quantity), 0) FROM order_item i "
				+ "JOIN participation p ON p.id = i.participation_id WHERE p.recruitment_id = ?", Integer.class,
				recruitmentId);
		assertThat(orderedQuantity()).isEqualTo(sum);
	}

}
