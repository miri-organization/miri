package com.miri.backend.recruitment;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.recruitment.repository.RecruitmentRepository;

/**
 * 다른 트랜잭션이 모집글 행을 잠근 상황을 만든다. 시간 대신 MySQL의 잠금 대기 상태로 진행 순서를 맞춘다.
 * 잠금 대기는 후행 요청의 세션이 대상 모집글 행의 PK 잠금을 기다리는 것으로만 판정한다. 다른 세션이나 다른 행의
 * 잠금 대기로는 통과하지 않는다.
 */
public final class RecruitmentLockSupport {

	private static final Duration WAIT_LIMIT = Duration.ofSeconds(10);

	/** 관찰용 연결의 접속·읽기 제한. 컨테이너가 응답하지 않으면 무한정 멈추지 않고 실패한다. */
	private static final Duration MONITOR_CONNECT_TIMEOUT = Duration.ofSeconds(5);

	private static final Duration MONITOR_SOCKET_TIMEOUT = Duration.ofSeconds(10);

	/** 관찰용 조회 한 번의 제한(초). 넘으면 JDBC 드라이버가 서버에 KILL QUERY를 보내 끊는다. */
	private static final int MONITOR_QUERY_TIMEOUT_SECONDS = 5;

	public static final Duration HOLD_LIMIT = WAIT_LIMIT.multipliedBy(3);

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
	 * 후행 요청. 결과와 요청이 쓰는 MySQL 세션 ID({@code CONNECTION_ID()})를 함께 담는다.
	 *
	 * @param result 요청의 결과. 요청이 던진 예외는 {@link ExecutionException}의 원인이다.
	 * @param session 요청의 트랜잭션이 연결을 얻으면 채워진다.
	 */
	public record TrackedRequest<T>(Future<T> result, CompletableFuture<Long> session) {

		public T get(long timeout, TimeUnit unit) throws Exception {
			return result.get(timeout, unit);
		}

	}

	/**
	 * 요청을 별도 스레드의 바깥 트랜잭션 안에서 실행하고 그 세션 ID를 기록한다. 서비스의 트랜잭션은 이 트랜잭션에 참여하므로
	 * 같은 연결을 쓰고, 요청이 끝나면 바로 커밋한다(실패했으면 롤백). 세션 ID 조회는 테이블을 읽지 않으므로 잠금이나
	 * REPEATABLE READ 스냅샷을 만들지 않는다.
	 */
	public static <T> TrackedRequest<T> submitTracked(ExecutorService executor, TransactionTemplate transactionTemplate,
			Callable<T> request) {
		JdbcTemplate jdbcTemplate = new JdbcTemplate(applicationDataSource(transactionTemplate));
		jdbcTemplate.setQueryTimeout(MONITOR_QUERY_TIMEOUT_SECONDS);
		CompletableFuture<Long> session = new CompletableFuture<>();
		Future<T> result = executor.submit(() -> {
			try {
				return transactionTemplate.execute(status -> {
					session.complete(jdbcTemplate.queryForObject("SELECT CONNECTION_ID()", Long.class));
					T value = call(request);
					// 참여한 서비스 트랜잭션이 실패했으면 전역 롤백 표시가 있다. 로컬로 표시해 예외 없이 롤백한다.
					if (status.isRollbackOnly()) {
						status.setRollbackOnly();
					}
					return value;
				});
			}
			finally {
				// 세션 ID를 기록하기 전에 실패했으면 대기하는 쪽이 멈추지 않게 한다. 이미 기록했으면 아무 일도 없다.
				session.completeExceptionally(new IllegalStateException("요청이 세션 ID를 기록하기 전에 끝났다"));
			}
		});
		return new TrackedRequest<>(result, session);
	}

	/**
	 * 두 요청의 모집글 행 잠금 획득 순서를 고정한다. 동시 출발 배리어는 어느 쪽이 먼저 잠글지 보장하지 않는다.
	 * <ol>
	 * <li>첫 요청을 바깥 트랜잭션 안에서 실행한다. 서비스의 트랜잭션이 여기에 참여하므로, 요청이 끝나도 잠금과 변경은 커밋 전이다.</li>
	 * <li>두 번째 요청을 시작하고, 그 세션이 모집글 행 잠금을 기다리는 것을 MySQL에서 확인한다.</li>
	 * <li>바깥 트랜잭션을 끝낸다. 첫 요청이 실패했으면 실제 요청처럼 롤백한다. 그 뒤 두 번째 요청이 잠금을 얻어 첫 요청의 결과를 본다.</li>
	 * </ol>
	 * 각 호출은 예외를 던지지 않고 결과를 돌려줘야 한다(실패는 결과 값으로 표현).
	 */
	public static <T> List<T> runInLockOrder(ExecutorService executor, TransactionTemplate transactionTemplate,
			MySQLContainer mysql, long recruitmentId, Callable<T> first, Callable<T> second) throws Exception {
		CountDownLatch firstDone = new CountDownLatch(1);
		CountDownLatch commit = new CountDownLatch(1);
		Future<T> firstResult = executor.submit(() -> transactionTemplate.execute(status -> {
			T result = call(first);
			// 참여한 서비스 트랜잭션이 실패했으면 전역 롤백 표시가 있다. 로컬로 표시해 예외 없이 롤백한다.
			if (status.isRollbackOnly()) {
				status.setRollbackOnly();
			}
			firstDone.countDown();
			await(commit);
			return result;
		}));
		try {
			assertThat(firstDone.await(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS)).as("첫 요청 처리").isTrue();
			TrackedRequest<T> secondRequest = submitTracked(executor, transactionTemplate, second);
			awaitLockWait(mysql, secondRequest, recruitmentId);
			commit.countDown();
			return List.of(firstResult.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS),
					secondRequest.get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS));
		}
		finally {
			commit.countDown();
		}
	}

	/**
	 * 후행 요청의 세션이 대상 모집글 행의 PK 잠금을 기다리기 시작할 때까지 기다린다. 요청이 먼저 끝나면 즉시 실패한다.
	 */
	public static void awaitLockWait(MySQLContainer mysql, TrackedRequest<?> waiting, long recruitmentId)
			throws Exception {
		awaitLockWait(mysql, waiting, recruitmentId, WAIT_LIMIT);
	}

	// performance_schema의 잠금 표에는 root 권한이 필요해 테스트 계정 대신 Testcontainers DB의 root로 연결한다.
	// Testcontainers는 root 비밀번호를 테스트 계정 비밀번호와 같게 설정한다.
	// 요청 쪽 잠금(data_locks)이 recruitment PRIMARY 인덱스의 해당 id 행이고, 그 잠금을 요청한 스레드의
	// 세션 ID(PROCESSLIST_ID)가 후행 요청의 세션일 때만 대기로 본다.
	static void awaitLockWait(MySQLContainer mysql, TrackedRequest<?> waiting, long recruitmentId, Duration limit)
			throws Exception {
		long session = awaitSession(waiting);
		SingleConnectionDataSource dataSource = monitorDataSource(mysql);
		try {
			JdbcTemplate monitor = monitor(dataSource);
			Instant deadline = Instant.now().plus(limit);
			while (Instant.now().isBefore(deadline)) {
				Integer waits = monitor.queryForObject("""
						SELECT COUNT(*) FROM performance_schema.data_lock_waits w
						JOIN performance_schema.data_locks l ON l.ENGINE_LOCK_ID = w.REQUESTING_ENGINE_LOCK_ID
						JOIN performance_schema.threads t ON t.THREAD_ID = w.REQUESTING_THREAD_ID
						WHERE t.PROCESSLIST_ID = ? AND l.OBJECT_SCHEMA = ? AND l.OBJECT_NAME = 'recruitment'
						AND l.INDEX_NAME = 'PRIMARY' AND l.LOCK_DATA = ?
						""", Integer.class, session, mysql.getDatabaseName(), String.valueOf(recruitmentId));
				if (waits != null && waits > 0) {
					return;
				}
				assertThat(waiting.result().isDone()).as("잠금을 기다리기 전에 요청이 끝났다").isFalse();
				// 조건을 다시 확인하기 전의 짧은 대기다. 진행 순서는 이 시간이 아니라 위 조건으로 맞춘다.
				Thread.sleep(20);
			}
			throw new AssertionError("후행 요청의 세션(" + session + ")이 모집글 " + recruitmentId + "의 잠금을 기다리지 않았다");
		}
		finally {
			dataSource.destroy();
		}
	}

	/** 지금 LOCK WAIT 상태인 트랜잭션 수. 세션과 행을 가리지 않는다(회귀 테스트의 전제 확인용). */
	static int countAllLockWaits(MySQLContainer mysql) {
		SingleConnectionDataSource dataSource = monitorDataSource(mysql);
		try {
			Integer waits = monitor(dataSource).queryForObject(
					"SELECT COUNT(*) FROM information_schema.innodb_trx WHERE trx_state = 'LOCK WAIT'", Integer.class);
			return waits == null ? 0 : waits;
		}
		finally {
			dataSource.destroy();
		}
	}

	/**
	 * Testcontainers DB의 테스트 계정 연결 전체(커넥션 풀 포함)에서 세션의 innodb_lock_wait_timeout 값을 읽는다.
	 * performance_schema는 root로만 읽을 수 있다.
	 */
	public static List<Integer> sessionLockWaitTimeouts(MySQLContainer mysql) {
		SingleConnectionDataSource dataSource = monitorDataSource(mysql);
		try {
			return monitor(dataSource).queryForList("""
					SELECT CAST(v.VARIABLE_VALUE AS SIGNED) FROM performance_schema.variables_by_thread v
					JOIN performance_schema.threads t ON t.THREAD_ID = v.THREAD_ID
					WHERE v.VARIABLE_NAME = 'innodb_lock_wait_timeout' AND t.PROCESSLIST_USER = ?
					""", Integer.class, mysql.getUsername());
		}
		finally {
			dataSource.destroy();
		}
	}

	private static long awaitSession(TrackedRequest<?> waiting) throws Exception {
		try {
			return waiting.session().get(WAIT_LIMIT.toSeconds(), TimeUnit.SECONDS);
		}
		catch (TimeoutException exception) {
			throw new AssertionError("후행 요청이 연결을 얻지 못했다", exception);
		}
	}

	private static SingleConnectionDataSource monitorDataSource(MySQLContainer mysql) {
		SingleConnectionDataSource dataSource = new SingleConnectionDataSource(mysql.getJdbcUrl(), "root",
				mysql.getPassword(), true);
		Properties properties = new Properties();
		properties.setProperty("connectTimeout", String.valueOf(MONITOR_CONNECT_TIMEOUT.toMillis()));
		properties.setProperty("socketTimeout", String.valueOf(MONITOR_SOCKET_TIMEOUT.toMillis()));
		dataSource.setConnectionProperties(properties);
		return dataSource;
	}

	private static JdbcTemplate monitor(DataSource dataSource) {
		JdbcTemplate monitor = new JdbcTemplate(dataSource);
		monitor.setQueryTimeout(MONITOR_QUERY_TIMEOUT_SECONDS);
		return monitor;
	}

	private static DataSource applicationDataSource(TransactionTemplate transactionTemplate) {
		if (transactionTemplate.getTransactionManager() instanceof JpaTransactionManager jpa
				&& jpa.getDataSource() != null) {
			return jpa.getDataSource();
		}
		throw new IllegalStateException("JPA 트랜잭션 매니저의 DataSource가 필요하다");
	}

	private static <T> T call(Callable<T> request) {
		try {
			return request.call();
		}
		catch (RuntimeException exception) {
			throw exception;
		}
		catch (Exception exception) {
			throw new IllegalStateException(exception);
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
