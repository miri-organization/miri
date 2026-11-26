package com.miri.backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.hibernate.exception.LockAcquisitionException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;

// 실제 커밋과 롤백을 확인하므로 @Transactional을 사용하지 않는다.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SignupServiceTests {

	private static final String PASSWORD = "correct-password";

	@Autowired
	private SignupService signupService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@Autowired
	private PasswordEncoder passwordEncoder;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MySQLContainer mysqlContainer;

	@AfterEach
	void cleanUp() {
		localCredentialRepository.deleteAllInBatch();
		memberRepository.deleteAllInBatch();
	}

	@Test
	void savesMemberAndCredentialWithNormalizedValues() {
		Member member = signupService.signup(" Kim@Example.COM ", PASSWORD, "Kim");

		Member saved = memberRepository.findById(member.getId()).orElseThrow();
		assertThat(saved.getEmail()).isEqualTo("kim@example.com");
		assertThat(saved.getNickname()).isEqualTo("Kim");
		assertThat(saved.isEmailVerified()).isFalse();
		assertThat(localCredentialRepository.findByMemberEmail("kim@example.com")).hasValueSatisfying(credential -> {
			assertThat(credential.getMemberId()).isEqualTo(member.getId());
			assertThat(credential.getPasswordHash()).startsWith("{bcrypt}").doesNotContain(PASSWORD);
			assertThat(passwordEncoder.matches(PASSWORD, credential.getPasswordHash())).isTrue();
		});
	}

	@Test
	void keepsSpacesInPassword() {
		signupService.signup("kim@example.com", "  pass  word  ", "kim");

		String hash = localCredentialRepository.findByMemberEmail("kim@example.com").orElseThrow().getPasswordHash();
		assertThat(passwordEncoder.matches("  pass  word  ", hash)).isTrue();
		assertThat(passwordEncoder.matches("pass  word", hash)).isFalse();
	}

	@Test
	void rejectsInvalidInputWithoutSaving() {
		assertError(ErrorCode.INVALID_EMAIL, () -> signupService.signup("kim", PASSWORD, "kim"));
		assertError(ErrorCode.INVALID_PASSWORD, () -> signupService.signup("kim@example.com", "short", "kim"));
		assertError(ErrorCode.INVALID_NICKNAME, () -> signupService.signup("kim@example.com", PASSWORD, "k"));

		assertStoredCount(0);
	}

	@Test
	void rejectsDuplicateEmailAfterNormalization() {
		signupService.signup("kim@example.com", PASSWORD, "kim");

		assertError(ErrorCode.DUPLICATE_EMAIL, () -> signupService.signup("KIM@example.com", PASSWORD, "lee"));
		assertStoredCount(1);
	}

	@Test
	void rejectsDuplicateNicknameIgnoringCase() {
		signupService.signup("kim@example.com", PASSWORD, "kim");

		assertError(ErrorCode.DUPLICATE_NICKNAME, () -> signupService.signup("lee@example.com", PASSWORD, "KIM"));
		assertStoredCount(1);
	}

	@Test
	void hashesPasswordOutsideTransaction() {
		List<Boolean> transactionActive = new ArrayList<>();
		SignupService service = service(new StubEncoder(raw -> {
			transactionActive.add(TransactionSynchronizationManager.isActualTransactionActive());
			return passwordEncoder.encode(raw);
		}), new TransactionTemplate(transactionManager));

		service.signup("kim@example.com", PASSWORD, "kim");

		assertThat(transactionActive).containsExactly(false);
	}

	@Test
	void rollsBackMemberWhenCredentialCannotBeSaved() {
		// 컬럼 길이(255)를 넘는 해시로 자격 증명 저장만 실패시킨다. 회원 INSERT는 이미 실행된 뒤다.
		RecordingTransactionTemplate transactions = new RecordingTransactionTemplate(transactionManager);
		SignupService service = service(new StubEncoder(raw -> "x".repeat(256)), transactions);

		// 중복이 아닌 무결성 오류는 중복 오류로 바꾸지 않는다.
		assertThatThrownBy(() -> service.signup("kim@example.com", PASSWORD, "kim"))
				.isInstanceOf(DataIntegrityViolationException.class);

		assertThat(transactions.executions).hasValue(1);
		assertStoredCount(0);
	}

	@Test
	void doesNotTranslateCheckViolationToDuplicate() {
		// 정규화를 거치지 않은 값이 저장되는 상황을 만들어 CHECK 위반을 일으킨다.
		TransactionTemplate insertsInvalidEmail = new TransactionTemplate(transactionManager) {
			@Override
			public <T> T execute(TransactionCallback<T> action) {
				return super.execute(status -> {
					memberRepository.saveAndFlush(Member.create("KIM@example.com", "kim"));
					return action.doInTransaction(status);
				});
			}
		};

		assertThatThrownBy(() -> service(passwordEncoder, insertsInvalidEmail).signup("lee@example.com", PASSWORD, "lee"))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertStoredCount(0);
	}

	@Test
	void savesOnlyOneMemberOnConcurrentSignupWithSameEmail() throws Exception {
		List<ErrorCode> results = signupConcurrently(List.of(
				new Request("kim@example.com", "kim1"), new Request("KIM@example.com", "kim2"),
				new Request("kim@example.com", "kim3"), new Request("kim@example.com", "kim4"),
				new Request("kim@example.com", "kim5")));

		assertThat(results).containsOnlyOnce((ErrorCode) null);
		assertThat(results).filteredOn(result -> result != null).hasSize(4).containsOnly(ErrorCode.DUPLICATE_EMAIL);
		assertStoredCount(1);
	}

	@Test
	void savesOnlyOneMemberOnConcurrentSignupWithSameNickname() throws Exception {
		List<ErrorCode> results = signupConcurrently(List.of(
				new Request("kim1@example.com", "kim"), new Request("kim2@example.com", "KIM"),
				new Request("kim3@example.com", "Kim"), new Request("kim4@example.com", "kIm"),
				new Request("kim5@example.com", "kiM")));

		assertThat(results).containsOnlyOnce((ErrorCode) null);
		assertThat(results).filteredOn(result -> result != null).hasSize(4).containsOnly(ErrorCode.DUPLICATE_NICKNAME);
		assertStoredCount(1);
	}

	@Test
	void retriesOnceInNewTransactionAfterRealDeadlock() throws Exception {
		RecordingTransactionTemplate transactions = new RecordingTransactionTemplate(transactionManager);
		SignupService service = service(passwordEncoder, transactions);
		ExecutorService executor = Executors.newFixedThreadPool(2);

		try (Connection first = rootConnection(); Connection monitor = rootConnection()) {
			// 첫 가입이 커밋되지 않은 동안 두 가입이 같은 이메일의 잠금을 기다린다.
			first.setAutoCommit(false);
			insertMember(first, "kim@example.com", "first");
			Future<ErrorCode> second = executor.submit(() -> result(service, new Request("kim@example.com", "kim2")));
			Future<ErrorCode> third = executor.submit(() -> result(service, new Request("kim@example.com", "kim3")));
			awaitLockWaits(monitor, 2);

			// 첫 가입이 롤백되면 두 가입이 모두 공유 잠금을 얻고 서로를 기다려 교착이 된다.
			first.rollback();

			List<ErrorCode> results = new ArrayList<>();
			results.add(second.get(30, TimeUnit.SECONDS));
			results.add(third.get(30, TimeUnit.SECONDS));
			assertThat(results).containsExactlyInAnyOrder(null, ErrorCode.DUPLICATE_EMAIL);
		}
		finally {
			executor.shutdownNow();
		}

		assertThat(transactions.executions).hasValue(3);
		assertThat(transactions.exceptions).filteredOn(CannotAcquireLockException.class::isInstance).singleElement()
				.satisfies(exception -> assertThat(exception.getCause()).isInstanceOfSatisfying(
						LockAcquisitionException.class, cause -> assertThat(cause.getErrorCode()).isEqualTo(1213)));
		assertStoredCount(1);
	}

	@Test
	void returnsUnavailableWhenDeadlockOccursAgain() {
		List<Integer> attempts = new ArrayList<>();
		TransactionTemplate alwaysDeadlock = new TransactionTemplate(transactionManager) {
			@Override
			public <T> T execute(TransactionCallback<T> action) {
				attempts.add(1);
				throw new CannotAcquireLockException("deadlock");
			}
		};

		assertError(ErrorCode.SERVICE_UNAVAILABLE,
				() -> service(passwordEncoder, alwaysDeadlock).signup("kim@example.com", PASSWORD, "kim"));
		assertThat(attempts).hasSize(2);
	}

	private SignupService service(PasswordEncoder encoder, TransactionTemplate transactions) {
		return new SignupService(memberRepository, localCredentialRepository, encoder, transactions);
	}

	// 모든 요청이 사전 중복 확인을 통과한 뒤 해싱 단계에서 만나도록 하여, DB 제약조건만으로 막히는 상황을 만든다.
	private List<ErrorCode> signupConcurrently(List<Request> requests) throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(requests.size());
		SignupService service = service(new StubEncoder(raw -> {
			try {
				String hash = passwordEncoder.encode(raw);
				barrier.await(20, TimeUnit.SECONDS);
				return hash;
			}
			catch (Exception exception) {
				throw new IllegalStateException(exception);
			}
		}), new TransactionTemplate(transactionManager));

		ExecutorService executor = Executors.newFixedThreadPool(requests.size());
		try {
			List<Callable<ErrorCode>> tasks = requests.stream()
					.map(request -> (Callable<ErrorCode>) () -> result(service, request)).toList();
			List<ErrorCode> results = new ArrayList<>();
			for (Future<ErrorCode> future : executor.invokeAll(tasks)) {
				results.add(future.get());
			}
			return results;
		}
		finally {
			executor.shutdownNow();
		}
	}

	/** 성공하면 null, 실패하면 오류 코드를 반환한다. */
	private static ErrorCode result(SignupService service, Request request) {
		try {
			service.signup(request.email(), PASSWORD, request.nickname());
			return null;
		}
		catch (BusinessException exception) {
			return exception.getErrorCode();
		}
	}

	private Connection rootConnection() throws Exception {
		// Testcontainers MySQL은 root 비밀번호를 사용자 비밀번호와 같게 설정한다.
		return DriverManager.getConnection(mysqlContainer.getJdbcUrl(), "root", mysqlContainer.getPassword());
	}

	private static void insertMember(Connection connection, String email, String nickname) throws Exception {
		try (PreparedStatement statement = connection.prepareStatement("insert into member "
				+ "(email, nickname, created_at, updated_at) values (?, ?, utc_timestamp(6), utc_timestamp(6))")) {
			statement.setString(1, email);
			statement.setString(2, nickname);
			statement.executeUpdate();
		}
	}

	private static void awaitLockWaits(Connection monitor, int expected) throws Exception {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
		while (System.nanoTime() < deadline) {
			try (Statement statement = monitor.createStatement(); ResultSet resultSet = statement.executeQuery(
					"select count(distinct requesting_engine_transaction_id) from performance_schema.data_lock_waits")) {
				resultSet.next();
				if (resultSet.getInt(1) == expected) {
					return;
				}
			}
			Thread.sleep(50);
		}
		throw new AssertionError("잠금을 기다리는 트랜잭션이 " + expected + "개가 되지 않았다.");
	}

	private void assertStoredCount(int expected) {
		assertThat(jdbcTemplate.queryForObject("select count(*) from member", Integer.class)).isEqualTo(expected);
		assertThat(jdbcTemplate.queryForObject("select count(*) from local_credential", Integer.class))
				.isEqualTo(expected);
	}

	private static void assertError(ErrorCode errorCode, ThrowingCallable callable) {
		assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
				exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
	}

	private record Request(String email, String nickname) {
	}

	private record StubEncoder(UnaryOperator<String> encoding) implements PasswordEncoder {

		@Override
		public String encode(CharSequence rawPassword) {
			return encoding.apply(rawPassword.toString());
		}

		@Override
		public boolean matches(CharSequence rawPassword, String encodedPassword) {
			throw new UnsupportedOperationException();
		}

	}

	private static class RecordingTransactionTemplate extends TransactionTemplate {

		private final List<RuntimeException> exceptions = new CopyOnWriteArrayList<>();

		private final AtomicInteger executions = new AtomicInteger();

		RecordingTransactionTemplate(PlatformTransactionManager transactionManager) {
			super(transactionManager);
		}

		@Override
		public <T> T execute(TransactionCallback<T> action) {
			executions.incrementAndGet();
			try {
				return super.execute(action);
			}
			catch (RuntimeException exception) {
				exceptions.add(exception);
				throw exception;
			}
		}

	}

}
