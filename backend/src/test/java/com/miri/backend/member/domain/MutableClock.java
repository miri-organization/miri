package com.miri.backend.member.domain;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

/**
 * sleep 없이 시간 경과를 표현하기 위한 테스트용 시계.
 */
public class MutableClock extends Clock {

	private Instant now = Instant.EPOCH;

	public void set(Instant now) {
		this.now = now;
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
