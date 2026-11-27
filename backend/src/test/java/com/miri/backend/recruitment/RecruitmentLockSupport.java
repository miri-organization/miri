package com.miri.backend.recruitment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.recruitment.repository.RecruitmentRepository;

/**
 * 다른 트랜잭션이 모집글 행을 잠근 상황을 만든다. 시간 대신 MySQL의 잠금 대기 상태로 진행 순서를 맞춘다.
 */
public final class RecruitmentLockSupport {

	private static final Duration WAIT_LIMIT = Duration.ofSeconds(10);

	private RecruitmentLockSupport() {
	}

	/** 별도 스레드에서 행을 잠그고, 반환된 래치를 열 때까지 트랜잭션을 유지한다. */
	public static CountDownLatch holdLock(ExecutorService executor, TransactionTemplate transactionTemplate,
			RecruitmentRepository repository, long recruitmentId) throws InterruptedException {
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
			repository.findByIdForUpdate(recruitmentId).orElseThrow();
			locked.countDown();
			await(release);
		}));
		assertThat(locked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
		return release;
	}

	/** 다른 트랜잭션이 행 잠금을 기다리기 시작할 때까지 기다린다. 진행 중인 요청이 끝나면 즉시 실패한다. */
	// information_schema.innodb_trx에는 PROCESS 권한이 필요해 테스트 계정 대신 Testcontainers DB의 root로 연결한다.
	// Testcontainers는 root 비밀번호를 테스트 계정 비밀번호와 같게 설정한다.
	public static void awaitLockWait(MySQLContainer mysql, Future<?> waiting) throws InterruptedException {
		SingleConnectionDataSource dataSource = new SingleConnectionDataSource(mysql.getJdbcUrl(), "root",
				mysql.getPassword(), true);
		try {
			JdbcTemplate monitor = new JdbcTemplate(dataSource);
			Instant limit = Instant.now().plus(WAIT_LIMIT);
			while (Instant.now().isBefore(limit)) {
				Integer waits = monitor.queryForObject(
						"SELECT COUNT(*) FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'",
						Integer.class);
				if (waits != null && waits > 0) {
					return;
				}
				assertThat(waiting.isDone()).as("잠금을 기다리기 전에 요청이 끝났다").isFalse();
				// 조건을 다시 확인하기 전의 짧은 대기다. 진행 순서는 이 시간이 아니라 위 조건으로 맞춘다.
				Thread.sleep(20);
			}
			throw new AssertionError("잠금 대기 상태가 되지 않았다");
		}
		finally {
			dataSource.destroy();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(WAIT_LIMIT.toSeconds() * 3, TimeUnit.SECONDS)).isTrue();
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(exception);
		}
	}

}
