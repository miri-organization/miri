package com.miri.backend.contribution.domain;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 한 계정의 예약과 종료(CAPTURE·RETURN) 원장에서 계산한 미종결 예약. 원장은 INSERT 전용이라 종료 여부를 따로 저장하지 않고 원본
 * 예약을 가리키는 종료 행의 유무로 판단한다. 쓰기 경로는 잠금 조회 결과로, 지갑 조회는 같은 읽기 스냅샷의 결과로 만든다.
 */
public final class Reservations {

	private final Map<Long, PointLedger> open;

	private Reservations(Map<Long, PointLedger> open) {
		this.open = open;
	}

	/** @param entries 한 계정의 RESERVE·CAPTURE·RETURN 원장 */
	public static Reservations of(Collection<PointLedger> entries) {
		Set<Long> resolved = entries.stream().filter(PointLedger::isResolution).map(PointLedger::getSourceReserveId)
				.collect(Collectors.toSet());
		Map<Long, PointLedger> open = new LinkedHashMap<>();
		entries.stream().filter(entry -> entry.isReserve() && !resolved.contains(entry.getId()))
				.sorted(Comparator.comparing(PointLedger::getId))
				.forEach(reserve -> open.put(reserve.getId(), reserve));
		return new Reservations(open);
	}

	/** 미종결 예약(만료 포함), 예약 PK 순. */
	public List<PointLedger> open() {
		return List.copyOf(open.values());
	}

	public boolean isOpen(PointLedger reserve) {
		return open.containsKey(reserve.getId());
	}

	/** 같은 트랜잭션에서 방금 기록한 종료를 반영한다. */
	public void resolve(PointLedger reserve) {
		open.remove(reserve.getId());
	}

	/** 기한이 지났지만 반환 원장이 아직 없는 예약 수. 지갑의 가용 잔액에 더한다. */
	public long expiredCount(Instant now) {
		return open.values().stream().filter(reserve -> reserve.isExpiredAt(now)).count();
	}

	/** 기한 안의 미종결 예약 수(지갑의 reservedPoints). */
	public long activeCount(Instant now) {
		return open.size() - expiredCount(now);
	}

}
