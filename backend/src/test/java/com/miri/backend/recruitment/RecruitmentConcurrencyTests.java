package com.miri.backend.recruitment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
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
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 같은 모집글에 대한 요청이 행 잠금으로 직렬화되는지 확인한다. 고정 sleep 없이 배리어와 MySQL 잠금 대기 상태로 순서를 맞춘다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RecruitmentConcurrencyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final Instant DEADLINE = Instant.parse("2026-12-01T05:30:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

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

	private final ExecutorService executor = Executors.newFixedThreadPool(3);

	private RecruitmentFixture fixture;

	private long hostId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		fixture.cafes().cafe(1, "가천커피", null, 0, true);
		recruitmentId = recruitmentService.create(hostId, request("제목", DEADLINE)).recruitmentId();
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// 마감이 먼저면 수정은 409, 수정이 먼저면 둘 다 성공한다. 어느 순서든 마감은 성공하고 최종 상태는 CLOSED다.
	@RepeatedTest(3)
	void serializesUpdateAndClose() throws Exception {
		List<Optional<ErrorCode>> results = runTogether(
				() -> recruitmentService.update(hostId, recruitmentId, request("수정", DEADLINE)),
				() -> recruitmentService.close(hostId, recruitmentId));

		Map<String, Object> row = row();
		assertThat(results.get(1)).isEmpty();
		assertThat(row).containsEntry("status", "CLOSED");
		assertThat(row.get("closed_at")).isNotNull();
		if (results.get(0).isEmpty()) {
			assertThat(row).containsEntry("title", "수정");
		}
		else {
			assertThat(results.get(0)).contains(ErrorCode.RECRUITMENT_NOT_OPEN);
			assertThat(row).containsEntry("title", "제목");
		}
	}

	// 취소는 OPEN과 CLOSED 모두에서 가능하므로 항상 성공한다. 마감은 취소보다 먼저 잠금을 얻었을 때만 성공한다.
	@RepeatedTest(3)
	void serializesCancelAndClose() throws Exception {
		List<Optional<ErrorCode>> results = runTogether(
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유")),
				() -> recruitmentService.close(hostId, recruitmentId));

		Map<String, Object> row = row();
		assertThat(results.get(0)).isEmpty();
		assertThat(row).containsEntry("status", "CANCELLED");
		assertThat(row.get("cancelled_at")).isNotNull();
		if (results.get(1).isEmpty()) {
			assertThat(row.get("closed_at")).as("마감 뒤 취소").isNotNull();
		}
		else {
			assertThat(results.get(1)).contains(ErrorCode.RECRUITMENT_NOT_OPEN);
			assertThat(row.get("closed_at")).as("OPEN에서 취소").isNull();
		}
	}

	// 잠금을 기다리는 동안 마감 시각이 지나면 잠금을 얻은 뒤의 시각으로 판정한다. 거부된 요청은 저장하지 않는다.
	@ParameterizedTest
	@ValueSource(strings = { "close", "update" })
	void judgesByTimeAfterAcquiringLock(String action) throws Exception {
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
		RecruitmentLockSupport.HeldLock held = RecruitmentLockSupport.holdLock(executor, transactionTemplate, recruitmentRepository,
				recruitmentId);
		RecruitmentLockSupport.TrackedRequest<?> waiting = RecruitmentLockSupport.submitTracked(executor,
				transactionTemplate, () -> action.equals("close")
				? recruitmentService.close(hostId, recruitmentId)
				: recruitmentService.update(hostId, recruitmentId, request("연장", DEADLINE.plusSeconds(1800))));
		RecruitmentLockSupport.awaitLockWait(mysql, waiting, recruitmentId);

		CLOCK.set(DEADLINE);
		// 잠금을 쥔 트랜잭션이 정상 종료했는지도 확인한다.
		held.release();

		assertThatThrownBy(() -> waiting.get(30, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class)
				.cause().isInstanceOf(BusinessException.class).extracting("errorCode")
				.isEqualTo(ErrorCode.RECRUITMENT_NOT_OPEN);
		Map<String, Object> row = row();
		assertThat(row).containsEntry("status", "OPEN").containsEntry("title", "제목");
		assertThat(row.get("closed_at")).isNull();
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

	private Map<String, Object> row() {
		return jdbcTemplate.queryForMap("SELECT status, title, closed_at, cancelled_at FROM recruitment WHERE id = ?",
				recruitmentId);
	}

	private static RecruitmentRequest request(String title, Instant deadline) {
		OffsetDateTime deadlineAt = deadline.atOffset(java.time.ZoneOffset.ofHours(9));
		return new RecruitmentRequest(title, 1L, "장소", deadlineAt, deadlineAt.plusMinutes(30), 6);
	}

}
