package com.miri.backend.recruitment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.recruitment.RecruitmentLockSupport.HeldLock;
import com.miri.backend.recruitment.RecruitmentLockSupport.TrackedRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

/**
 * {@link RecruitmentLockSupport#awaitLockWait}가 후행 요청의 세션이 대상 모집글 행을 기다릴 때만 통과하는지 확인한다.
 * 각 실패 사례에서는 무관한 LOCK WAIT이 실제로 있음을 함께 확인한다. 세션과 행을 가리지 않던 이전 검사라면 이 상황에서
 * 후행 요청이 잠금에 닿기 전에 통과해, 잠금 순서를 고정했다고 믿은 동시성 테스트가 거짓으로 통과할 수 있었다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RecruitmentLockSupportTests {

	/** 실패 사례의 판정 시간. 통과 사례는 기본 제한(10초) 안에 바로 끝난다. */
	private static final Duration SHORT_LIMIT = Duration.ofSeconds(2);

	private static final String INSERT = "INSERT INTO recruitment (host_id, cafe_id, title, pickup_place, deadline_at, "
			+ "expected_return_at, max_quantity, ordered_quantity, status, created_at, updated_at) VALUES (?, 1, '제목', "
			+ "'장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, 'OPEN', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))";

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

	private TransactionTemplate transactionTemplate;

	private long target;

	private long other;

	@BeforeEach
	void setUp() {
		fixture = new RecruitmentFixture(jdbcTemplate);
		long hostId = fixture.member("host@example.com", "host");
		fixture.cafes().cafe(1, "테스트카페", null, 0, true);
		jdbcTemplate.update(INSERT, hostId);
		jdbcTemplate.update(INSERT, hostId);
		target = jdbcTemplate.queryForObject("SELECT MIN(id) FROM recruitment", Long.class);
		other = jdbcTemplate.queryForObject("SELECT MAX(id) FROM recruitment", Long.class);
		transactionTemplate = new TransactionTemplate(transactionManager);
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// 다른 세션이 대상 행을 기다려도, 후행 요청이 아직 잠금을 요청하지 않았으면 통과하지 않는다.
	@Test
	void ignoresLockWaitOfAnotherSession() throws Exception {
		HeldLock held = RecruitmentLockSupport.holdLock(executor, transactionTemplate, recruitmentRepository, target);
		Future<?> unrelated = executor.submit(() -> transactionTemplate
				.executeWithoutResult(status -> recruitmentRepository.findByIdForUpdate(target).orElseThrow()));
		CountDownLatch proceed = new CountDownLatch(1);
		TrackedRequest<Boolean> trailing = RecruitmentLockSupport.submitTracked(executor, transactionTemplate,
				() -> proceed.await(30, TimeUnit.SECONDS));
		try {
			awaitAnyLockWait();

			assertThatThrownBy(() -> RecruitmentLockSupport.awaitLockWait(mysql, trailing, target, SHORT_LIMIT))
					.isInstanceOf(AssertionError.class).hasMessageContaining("잠금을 기다리지 않았다");
			assertThat(RecruitmentLockSupport.countAllLockWaits(mysql)).as("무관한 대기가 판정 내내 있었다").isPositive();
		}
		finally {
			proceed.countDown();
			held.signalRelease();
		}
		assertThat(trailing.get(10, TimeUnit.SECONDS)).isTrue();
		held.release();
		unrelated.get(10, TimeUnit.SECONDS);
	}

	// 후행 요청이 다른 모집글 행을 기다리면 대상 행의 대기로 보지 않는다. 그 행으로 물으면 통과한다.
	@Test
	void ignoresLockWaitOnAnotherRecruitment() throws Exception {
		HeldLock held = RecruitmentLockSupport.holdLock(executor, transactionTemplate, recruitmentRepository, other);
		TrackedRequest<Long> trailing = RecruitmentLockSupport.submitTracked(executor, transactionTemplate,
				() -> recruitmentRepository.findByIdForUpdate(other).orElseThrow().getId());
		try {
			awaitAnyLockWait();

			assertThatThrownBy(() -> RecruitmentLockSupport.awaitLockWait(mysql, trailing, target, SHORT_LIMIT))
					.isInstanceOf(AssertionError.class).hasMessageContaining("잠금을 기다리지 않았다");
			assertThat(RecruitmentLockSupport.countAllLockWaits(mysql)).as("무관한 대기가 판정 내내 있었다").isPositive();
			RecruitmentLockSupport.awaitLockWait(mysql, trailing, other);
		}
		finally {
			held.signalRelease();
		}
		held.release();
		assertThat(trailing.get(10, TimeUnit.SECONDS)).isEqualTo(other);
	}

	// 후행 요청의 세션이 대상 행을 기다리면 통과하고, 잠금이 풀리면 요청이 끝난다.
	@Test
	void detectsLockWaitOfTrailingSessionOnTarget() throws Exception {
		HeldLock held = RecruitmentLockSupport.holdLock(executor, transactionTemplate, recruitmentRepository, target);
		TrackedRequest<Long> trailing = RecruitmentLockSupport.submitTracked(executor, transactionTemplate,
				() -> recruitmentRepository.findByIdForUpdate(target).orElseThrow().getId());
		try {
			RecruitmentLockSupport.awaitLockWait(mysql, trailing, target);
			assertThat(trailing.result().isDone()).as("잠금이 풀리기 전에는 끝나지 않는다").isFalse();
		}
		finally {
			held.signalRelease();
		}
		held.release();
		assertThat(trailing.get(10, TimeUnit.SECONDS)).isEqualTo(target);
	}

	/** 무관한 대기가 생길 때까지 기다린다. 실패 사례의 전제다. */
	private void awaitAnyLockWait() throws InterruptedException {
		Instant deadline = Instant.now().plusSeconds(10);
		while (RecruitmentLockSupport.countAllLockWaits(mysql) == 0) {
			assertThat(Instant.now()).as("무관한 잠금 대기가 생기지 않았다").isBefore(deadline);
			Thread.sleep(20);
		}
	}

}
