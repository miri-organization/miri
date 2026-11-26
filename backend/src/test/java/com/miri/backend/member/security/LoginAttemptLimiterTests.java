package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.global.security.LoginLimitExceededException;
import com.miri.backend.member.domain.MutableClock;
import com.miri.backend.member.security.LoginAttemptLimiter.Attempt;

class LoginAttemptLimiterTests {

	private static final Instant START = Instant.parse("2026-11-25T00:00:00Z");

	private static final Duration WINDOW = Duration.ofMinutes(15);

	private static final String EMAIL = "kim@example.com";

	private static final String IP = "10.0.0.1";

	private final MutableClock clock = new MutableClock();

	private final LoginAttemptLimiter limiter = new LoginAttemptLimiter(clock);

	@BeforeEach
	void setUp() {
		clock.set(START);
	}

	// 기준별 제한

	@Test
	void limitsFiveFailuresPerEmailAndIp() {
		fail(5, EMAIL, IP);

		assertBlocked(EMAIL, IP, WINDOW);
		assertAllowed(EMAIL, "10.0.0.2");
		assertAllowed("lee@example.com", IP);
	}

	@Test
	void limitsThirtyFailuresPerEmailAcrossIps() {
		for (int i = 1; i <= 6; i++) {
			fail(5, EMAIL, "10.0.0." + i);
		}

		assertBlocked(EMAIL, "10.0.0.7", WINDOW);
		assertAllowed("lee@example.com", "10.0.0.7");
	}

	@Test
	void limitsHundredFailuresPerIpAcrossEmails() {
		for (int i = 1; i <= 100; i++) {
			fail(1, "member" + i + "@example.com", IP);
		}

		assertBlocked("new@example.com", IP, WINDOW);
		assertAllowed("new@example.com", "10.0.0.2");
	}

	@Test
	void countsInvalidEmailTowardIpLimit() {
		fail(100, null, IP);

		assertBlocked(null, IP, WINDOW);
		assertBlocked(EMAIL, IP, WINDOW);
	}

	// 만료

	@Test
	void expiresEachFailureAfterFifteenMinutes() {
		for (int i = 0; i < 5; i++) {
			clock.set(START.plusSeconds(60 * i));
			fail(1, EMAIL, IP);
		}

		clock.set(START.plus(WINDOW).minusSeconds(1));
		assertBlocked(EMAIL, IP, Duration.ofSeconds(1));

		// 가장 오래된 실패 하나만 만료되므로 한 번만 더 시도할 수 있다.
		clock.set(START.plus(WINDOW));
		fail(1, EMAIL, IP);
		assertBlocked(EMAIL, IP, Duration.ofSeconds(60));
	}

	@Test
	void doesNotExtendLimitByRejectedAttempts() {
		fail(5, EMAIL, IP);
		clock.set(START.plus(WINDOW).minusSeconds(1));
		for (int i = 0; i < 10; i++) {
			assertBlocked(EMAIL, IP, Duration.ofSeconds(1));
		}

		clock.set(START.plus(WINDOW));
		assertAllowed(EMAIL, IP);
	}

	// 성공과 예약 해제

	@Test
	void doesNotResetIpFailuresOnSuccess() {
		for (int i = 1; i <= 24; i++) {
			fail(4, "member" + i + "@example.com", IP);
		}
		fail(3, EMAIL, IP);

		// IP 실패는 99건이다.
		limiter.reserve(EMAIL, IP).succeed();

		fail(1, EMAIL, IP);
		assertBlocked("new@example.com", IP, WINDOW);
	}

	@Test
	void resetsEmailAndCurrentIpPairOnSuccess() {
		fail(4, EMAIL, IP);
		fail(5, EMAIL, "10.0.0.2");
		limiter.reserve(EMAIL, IP).succeed();

		fail(4, EMAIL, IP);
		assertAllowed(EMAIL, IP);
		// 다른 IP의 실패는 이 로그인과 무관하므로 유지한다.
		assertBlocked(EMAIL, "10.0.0.2", WINDOW);
		// 이메일 전체 기준은 초기화되었다(4건 + 5 * 5 = 29건).
		for (int i = 3; i <= 7; i++) {
			fail(5, EMAIL, "10.0.0." + i);
		}
		assertAllowed(EMAIL, "10.0.0.8");
	}

	@Test
	void releasesReservationWithoutCountingFailure() {
		for (int i = 0; i < 10; i++) {
			limiter.reserve(EMAIL, IP).release();
		}

		assertThat(counters()).isEmpty();
		fail(5, EMAIL, IP);
		assertBlocked(EMAIL, IP, WINDOW);
	}

	@Test
	void ignoresReleaseAfterResultIsRecorded() {
		for (int i = 0; i < 5; i++) {
			Attempt attempt = limiter.reserve(EMAIL, IP);
			attempt.fail();
			attempt.release();
		}

		assertBlocked(EMAIL, IP, WINDOW);
	}

	// 동시성

	@Test
	void countsAttemptsInProgress() {
		List<Attempt> attempts = new ArrayList<>();
		for (int i = 0; i < 5; i++) {
			attempts.add(limiter.reserve(EMAIL, IP));
		}

		// 결과가 나오지 않은 시도가 자리를 차지하고 있다.
		assertBlocked(EMAIL, IP, Duration.ofSeconds(1));
		attempts.getFirst().release();
		assertAllowed(EMAIL, IP);
	}

	@Test
	void keepsAttemptsInProgressWhenAnotherSucceeds() {
		List<Attempt> attempts = new ArrayList<>();
		for (int i = 0; i < 4; i++) {
			attempts.add(limiter.reserve(EMAIL, IP));
		}
		limiter.reserve(EMAIL, IP).succeed();

		attempts.forEach(Attempt::fail);

		fail(1, EMAIL, IP);
		assertBlocked(EMAIL, IP, WINDOW);
	}

	@Test
	void doesNotExceedLimitOnConcurrentAttempts() throws Exception {
		int threads = 50;
		CyclicBarrier barrier = new CyclicBarrier(threads);
		ExecutorService executor = Executors.newFixedThreadPool(threads);
		try {
			Callable<Boolean> task = () -> {
				barrier.await(10, TimeUnit.SECONDS);
				try {
					limiter.reserve(EMAIL, IP).fail();
					return true;
				}
				catch (LoginLimitExceededException exception) {
					return false;
				}
			};
			int allowed = 0;
			for (Future<Boolean> future : executor.invokeAll(Collections.nCopies(threads, task))) {
				allowed += future.get() ? 1 : 0;
			}
			assertThat(allowed).isEqualTo(5);
		}
		finally {
			executor.shutdownNow();
		}
	}

	// 메모리

	@Test
	void removesExpiredCounters() {
		fail(1, EMAIL, IP);
		fail(1, "lee@example.com", "10.0.0.2");
		assertThat(counters()).hasSize(6);

		clock.set(START.plus(WINDOW));
		limiter.reserve("park@example.com", "10.0.0.3").fail();

		assertThat(counters()).hasSize(3);
	}

	@Test
	void doesNotRemoveCounterOfAttemptInProgress() {
		Attempt attempt = limiter.reserve(EMAIL, IP);

		clock.set(START.plus(WINDOW.multipliedBy(2)));
		limiter.reserve("lee@example.com", "10.0.0.2").fail();
		attempt.fail();

		fail(4, EMAIL, IP);
		assertBlocked(EMAIL, IP, WINDOW);
	}

	@Test
	void rejectsNewKeysWhenFullInsteadOfEvictingExistingFailures() {
		LoginAttemptLimiter small = new LoginAttemptLimiter(clock, 4);
		for (int i = 0; i < 5; i++) {
			small.reserve(EMAIL, IP).fail();
		}

		// 새 시도에는 카운터가 최대 3개 필요하지만 남은 자리는 1개다.
		assertThatThrownBy(() -> small.reserve("lee@example.com", "10.0.0.2"))
				.isInstanceOf(LoginLimitExceededException.class);
		assertThat((Map<?, ?>) ReflectionTestUtils.getField(small, "counters")).hasSize(3);
		// 기존 제한은 유지된다.
		assertThatThrownBy(() -> small.reserve(EMAIL, IP)).isInstanceOf(LoginLimitExceededException.class);

		clock.set(START.plus(WINDOW));
		assertThatCode(() -> small.reserve("lee@example.com", "10.0.0.2").release()).doesNotThrowAnyException();
	}

	private void fail(int count, String email, String ip) {
		for (int i = 0; i < count; i++) {
			limiter.reserve(email, ip).fail();
		}
	}

	private void assertAllowed(String email, String ip) {
		assertThatCode(() -> limiter.reserve(email, ip).release()).doesNotThrowAnyException();
	}

	private void assertBlocked(String email, String ip, Duration retryAfter) {
		assertThatThrownBy(() -> limiter.reserve(email, ip)).isInstanceOfSatisfying(LoginLimitExceededException.class,
				exception -> assertThat(exception.getRetryAfter()).isEqualTo(retryAfter));
	}

	private Map<?, ?> counters() {
		return (Map<?, ?>) ReflectionTestUtils.getField(limiter, "counters");
	}

}
