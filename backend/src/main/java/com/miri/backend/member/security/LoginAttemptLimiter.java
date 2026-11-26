package com.miri.backend.member.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.miri.backend.global.security.LoginLimitExceededException;

import lombok.RequiredArgsConstructor;

/**
 * 최근 15분의 로그인 실패를 세어 시도를 제한한다. 단일 서버의 메모리를 사용하며 재시작하면 초기화된다.
 * <p>
 * 인증 결과를 기다리는 시도도 실패할 수 있으므로 한도에 포함한다. 확인과 예약을 한 잠금 안에서 처리하여 동시 요청이 한도를 넘지 못하게 한다.
 */
@Component
class LoginAttemptLimiter {

	private static final Duration WINDOW = Duration.ofMinutes(15);

	private static final Duration CLEANUP_INTERVAL = Duration.ofMinutes(1);

	private static final Duration RETRY_AFTER_IN_PROGRESS = Duration.ofSeconds(1);

	private static final int MAX_COUNTERS = 30_000;

	private final Clock clock;

	private final int maxCounters;

	private final Map<Key, Counter> counters = new HashMap<>();

	private Instant nextCleanup = Instant.MIN;

	@Autowired
	LoginAttemptLimiter(Clock clock) {
		this(clock, MAX_COUNTERS);
	}

	LoginAttemptLimiter(Clock clock, int maxCounters) {
		this.clock = clock;
		this.maxCounters = maxCounters;
	}

	/**
	 * 인증하기 전에 시도를 예약한다. 호출한 쪽은 결과와 관계없이 {@link Attempt#release()}를 호출해야 한다.
	 * @param email 정규화된 이메일. 형식이 잘못되었으면 null이며 IP 기준만 적용한다.
	 */
	synchronized Attempt reserve(@Nullable String email, String clientIp) {
		Instant now = clock.instant();
		removeExpiredCounters(now);

		List<Key> keys = keys(email, clientIp);
		Duration retryAfter = Duration.ZERO;
		int newCounters = 0;
		for (Key key : keys) {
			Counter counter = counters.get(key);
			if (counter == null) {
				newCounters++;
				continue;
			}
			Duration wait = counter.retryAfter(key.limit(), now);
			retryAfter = wait.compareTo(retryAfter) > 0 ? wait : retryAfter;
		}
		if (retryAfter.isPositive()) {
			throw new LoginLimitExceededException(retryAfter);
		}
		// 기존 기록을 지우면 대량의 이메일로 제한을 풀 수 있으므로 새 시도를 거부한다.
		if (counters.size() + newCounters > maxCounters) {
			throw new LoginLimitExceededException(CLEANUP_INTERVAL);
		}

		keys.forEach(key -> counters.computeIfAbsent(key, ignored -> new Counter()).reserved++);
		return new Attempt(keys);
	}

	private synchronized void finish(List<Key> keys, Result result) {
		Instant now = clock.instant();
		for (Key key : keys) {
			Counter counter = counters.get(key);
			counter.reserved--;
			if (result == Result.FAILURE) {
				counter.failures.addLast(now);
			}
			// 성공해도 IP 전체 기준은 초기화하지 않는다.
			if (result == Result.SUCCESS && key.limit() != Limit.IP) {
				counter.failures.clear();
			}
			if (counter.isEmpty()) {
				counters.remove(key);
			}
		}
	}

	private void removeExpiredCounters(Instant now) {
		if (now.isBefore(nextCleanup)) {
			return;
		}
		nextCleanup = now.plus(CLEANUP_INTERVAL);
		counters.values().removeIf(counter -> {
			counter.removeExpiredFailures(now);
			return counter.isEmpty();
		});
	}

	private static List<Key> keys(@Nullable String email, String clientIp) {
		Key ip = new Key(Limit.IP, null, clientIp);
		if (email == null) {
			return List.of(ip);
		}
		return List.of(new Key(Limit.EMAIL_AND_IP, email, clientIp), new Key(Limit.EMAIL, email, null), ip);
	}

	private enum Limit {

		EMAIL_AND_IP(5), EMAIL(30), IP(100);

		private final int maxFailures;

		Limit(int maxFailures) {
			this.maxFailures = maxFailures;
		}

	}

	private enum Result {

		SUCCESS, FAILURE, RELEASED

	}

	private record Key(Limit limit, @Nullable String email, @Nullable String clientIp) {
	}

	private static final class Counter {

		// 한도까지만 추가되므로 크기가 한도를 넘지 않는다.
		private final Deque<Instant> failures = new ArrayDeque<>();

		private int reserved;

		private Duration retryAfter(Limit limit, Instant now) {
			removeExpiredFailures(now);
			if (failures.size() + reserved < limit.maxFailures) {
				return Duration.ZERO;
			}
			if (reserved > 0) {
				return RETRY_AFTER_IN_PROGRESS;
			}
			return Duration.between(now, failures.getFirst().plus(WINDOW));
		}

		private void removeExpiredFailures(Instant now) {
			while (!failures.isEmpty() && !failures.getFirst().plus(WINDOW).isAfter(now)) {
				failures.removeFirst();
			}
		}

		private boolean isEmpty() {
			return failures.isEmpty() && reserved == 0;
		}

	}

	@RequiredArgsConstructor
	final class Attempt {

		private final List<Key> keys;

		private boolean finished;

		void succeed() {
			finishOnce(Result.SUCCESS);
		}

		void fail() {
			finishOnce(Result.FAILURE);
		}

		/** 결과가 기록되지 않은 예약을 되돌린다. 이미 기록되었으면 아무 일도 하지 않는다. */
		void release() {
			finishOnce(Result.RELEASED);
		}

		private void finishOnce(Result result) {
			if (!finished) {
				finished = true;
				finish(keys, result);
			}
		}

	}

}
