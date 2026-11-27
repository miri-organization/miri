package com.miri.backend.recruitment;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * 여러 스레드가 함께 읽는 테스트용 시계. 동시성 테스트에서 다른 스레드가 바꾼 시각을 바로 보도록 volatile로 둔다.
 */
public class SharedClock extends Clock {

	private volatile Instant now = Instant.EPOCH;

	public void set(Instant now) {
		this.now = now;
	}

	public void advance(Duration duration) {
		this.now = now.plus(duration);
	}

	@Override
	public Instant instant() {
		return now;
	}

	@Override
	public ZoneId getZone() {
		return ZoneOffset.UTC;
	}

	@Override
	public Clock withZone(ZoneId zone) {
		throw new UnsupportedOperationException();
	}

}
