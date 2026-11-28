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

	/**
	 * 별도 스레드에서 행을 잠그고, {@link HeldLock#release()}를 부를 때까지 트랜잭션을 유지한다.
	 * 잠금을 쥔 스레드는 최대 {@link #HOLD_LIMIT} 동안만 기다리며, 그 안에 해제하지 않으면 예외로 롤백한다.
	 * 이 실패는 {@link HeldLock#release()}에서 드러난다.
	 */
	public static HeldLock holdLock(ExecutorService executor, TransactionTemplate transactionTemplate,
			RecruitmentRepository repository, long recruitmentId) throws InterruptedException {
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> holder = executor.submit(() -> transactionTemplate.executeWithoutResult(status -> {
			repository.findByIdForUpdate(recruitmentId).orElseThrow();
			locked.countDown();
			await(release);
		}));
		assertThat(locked.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).as("행 잠금 획득").isTrue();
		return new HeldLock(release, holder);
	}

	public static final Duration HOLD_LIMIT = WAIT_LIMIT.multipliedBy(3);

	/** 잠금을 쥔 트랜잭션. 테스트는 결과를 반드시 {@link #release()}로 확인한다. */
	public record HeldLock(CountDownLatch releaseSignal, Future<?> holder) {

		/** 아직 잠금을 쥐고 있는지. 쥔 스레드가 먼저 끝났다면 잠금도 이미 풀렸다. */
		public void assertHolding() {
			assertThat(holder.isDone()).as("잠금을 쥔 트랜잭션이 해제 전에 끝났다").isFalse();
		}

		/** 잠금을 풀고, 쥐고 있던 트랜잭션이 예외 없이 끝났는지 확인한다. */
		public void release() throws Exception {
			releaseSignal.countDown();
			holder.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
		}

		/** 테스트가 이미 실패했을 때 결과 확인 없이 잠금만 푼다. */
		public void signalRelease() {
			releaseSignal.countDown();
		}

	}

	/**
	 * 두 요청의 모집글 행 잠금 획득 순서를 고정한다. 동시 출발 배리어는 어느 쪽이 먼저 잠글지 보장하지 않는다.
	 * <ol>
	 * <li>첫 요청을 바깥 트랜잭션 안에서 실행한다. 서비스의 트랜잭션이 여기에 참여하므로, 요청이 끝나도 잠금과 변경은 커밋 전이다.</li>
	 * <li>두 번째 요청을 시작하고, MySQL에서 행 잠금을 기다리는 것을 확인한다.</li>
	 * <li>바깥 트랜잭션을 끝낸다. 첫 요청이 실패했으면 실제 요청처럼 롤백한다. 그 뒤 두 번째 요청이 잠금을 얻어 첫 요청의 결과를 본다.</li>
	 * </ol>
	 * 각 호출은 예외를 던지지 않고 결과를 돌려줘야 한다(실패는 결과 값으로 표현).
	 */
	public static <T> java.util.List<T> runInLockOrder(ExecutorService executor, TransactionTemplate transactionTemplate,
			MySQLContainer mysql, java.util.concurrent.Callable<T> first, java.util.concurrent.Callable<T> second)
			throws Exception {
		CountDownLatch firstDone = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		Future<T> firstResult = executor.submit(() -> transactionTemplate.execute(status -> {
			try {
				T result = first.call();
				// 참여한 서비스 트랜잭션이 실패했으면 전역 롤백 표시가 있다. 로컬로 표시해 예외 없이 롤백한다.
				if (status.isRollbackOnly()) {
					status.setRollbackOnly();
				}
				firstDone.countDown();
				await(commit);
				return result;
			}
			catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
		}));
		try {
			assertThat(firstDone.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).as("첫 요청 처리").isTrue();
			Future<T> secondResult = executor.submit(second);
			awaitLockWait(mysql, secondResult);
			commit.countDown();
			return java.util.List.of(firstResult.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS),
					secondResult.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
		}
		finally {
			commit.countDown();
		}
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

	/**
	 * Testcontainers DB의 테스트 계정 연결 전체(커넥션 풀 포함)에서 세션의 innodb_lock_wait_timeout 값을 읽는다.
	 * performance_schema는 root로만 읽을 수 있다.
	 */
	public static java.util.List<Integer> sessionLockWaitTimeouts(MySQLContainer mysql) {
		SingleConnectionDataSource dataSource = new SingleConnectionDataSource(mysql.getJdbcUrl(), "root",
				mysql.getPassword(), true);
		try {
			return new JdbcTemplate(dataSource).queryForList("""
					SELECT CAST(v.VARIABLE_VALUE AS SIGNED) FROM performance_schema.variables_by_thread v
					JOIN performance_schema.threads t ON t.THREAD_ID = v.THREAD_ID
					WHERE v.VARIABLE_NAME = 'innodb_lock_wait_timeout' AND t.PROCESSLIST_USER = ?
					""", Integer.class, mysql.getUsername());
		}
		finally {
			dataSource.destroy();
		}
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(HOLD_LIMIT.toSeconds(), TimeUnit.SECONDS)).as("해제 신호 대기").isTrue();
		}
		catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(exception);
		}
	}

}
