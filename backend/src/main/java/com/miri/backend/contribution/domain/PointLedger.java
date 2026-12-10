package com.miri.backend.contribution.domain;

import java.time.Duration;
import java.time.Instant;

import org.hibernate.annotations.Immutable;
import org.jspecify.annotations.Nullable;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 포인트 원장 한 행(설계 §5). INSERT 전용이라 {@link Immutable}로 두고 변경 메서드가 없다. 종류별 모양(부호·원본 연결·작업 키)은
 * 아래 생성 메서드가 만들고 V12의 {@code ck_point_ledger_shape}가 한 번 더 보장한다.
 *
 * <p>작업 키가 중복 처리를 막는다. 예약은 참여 PK로({@code RESERVE:<participationId>}), 확정·반환은 원본 예약 PK로
 * ({@code RESOLVE:<reserveId>}) 같은 키를 써서 한 예약에 CAPTURE와 RETURN 중 하나만 생기고, 적립은 예약당 하나다.
 *
 * <p>만료는 저장하는 상태가 아니다. 종료(CAPTURE·RETURN) 행이 없고 {@code expires_at <= now}인 예약을 읽을 때 만료로 본다(설계 §7).
 */
@Entity
@Immutable
@Table(name = "point_ledger")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointLedger {

	public static final long WELCOME_POINTS = 5;

	/** 최초 예약 시각부터 정확히 7일(168시간). 마감 연장이나 결제 취소·재결제로 바뀌지 않는다(설계 §7, 정책 03). */
	public static final Duration RESERVATION_PERIOD = Duration.ofDays(7);

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "account_member_id", nullable = false)
	private Long accountMemberId;

	@Column(name = "operation_key", nullable = false, length = 96)
	private String operationKey;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 8)
	private PointLedgerKind kind;

	@Column(nullable = false)
	private long delta;

	@Column(name = "source_reserve_id")
	private @Nullable Long sourceReserveId;

	@Column(name = "recruitment_id")
	private @Nullable Long recruitmentId;

	@Column(name = "participation_id")
	private @Nullable Long participationId;

	@Column(name = "expires_at")
	private @Nullable Instant expiresAt;

	@Enumerated(EnumType.STRING)
	@Column(length = 24)
	private @Nullable PointReturnReason reason;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	private PointLedger(Long accountMemberId, String operationKey, PointLedgerKind kind, long delta,
			@Nullable Long sourceReserveId, @Nullable Long recruitmentId, @Nullable Long participationId,
			@Nullable Instant expiresAt, @Nullable PointReturnReason reason, Instant createdAt) {
		this.accountMemberId = accountMemberId;
		this.operationKey = operationKey;
		this.kind = kind;
		this.delta = delta;
		this.sourceReserveId = sourceReserveId;
		this.recruitmentId = recruitmentId;
		this.participationId = participationId;
		this.expiresAt = expiresAt;
		this.reason = reason;
		this.createdAt = createdAt;
	}

	public static String welcomeKey(Long memberId) {
		return "WELCOME:" + memberId;
	}

	public static PointLedger welcome(Long memberId, Instant now) {
		return new PointLedger(memberId, welcomeKey(memberId), PointLedgerKind.WELCOME, WELCOME_POINTS, null, null,
				null, null, null, now);
	}

	/** 결제 필수 모집의 비담당 신규 참여에 1P를 예약한다. 만료 시각은 지금부터 7일 뒤로 고정한다. */
	public static PointLedger reserve(Long memberId, Long recruitmentId, Long participationId, Instant now) {
		return new PointLedger(memberId, "RESERVE:" + participationId, PointLedgerKind.RESERVE, -1, null,
				recruitmentId, participationId, now.plus(RESERVATION_PERIOD), null, now);
	}

	/** A7 최초 수령으로 예약을 확정한다. 이미 차감했으므로 가용 잔액 변화는 0이다. */
	public static PointLedger capture(PointLedger reserve, Instant now) {
		reserve.requireReserve();
		return new PointLedger(reserve.accountMemberId, resolveKey(reserve), PointLedgerKind.CAPTURE, 0, reserve.id,
				null, null, null, null, now);
	}

	public static PointLedger returned(PointLedger reserve, PointReturnReason reason, Instant now) {
		reserve.requireReserve();
		return new PointLedger(reserve.accountMemberId, resolveKey(reserve), PointLedgerKind.RETURN, 1, reserve.id,
				null, null, null, reason, now);
	}

	/** 같은 트랜잭션에서 확정한 예약에 대해 담당자에게 1P를 적립한다. */
	public static PointLedger earn(PointLedger reserve, Long hostId, Instant now) {
		reserve.requireReserve();
		return new PointLedger(hostId, "EARN:" + reserve.id, PointLedgerKind.EARN, 1, reserve.id, null, null, null,
				null, now);
	}

	public boolean isReserve() {
		return kind == PointLedgerKind.RESERVE;
	}

	/** 확정 또는 반환 행. 원본 예약 하나를 종료한다. */
	public boolean isResolution() {
		return kind == PointLedgerKind.CAPTURE || kind == PointLedgerKind.RETURN;
	}

	/** 예약에서 정확히 7일이 지났는지. 정각도 만료다({@code expires_at <= now}). */
	public boolean isExpiredAt(Instant now) {
		requireReserve();
		return expiresAt != null && !expiresAt.isAfter(now);
	}

	private static String resolveKey(PointLedger reserve) {
		return "RESOLVE:" + reserve.id;
	}

	private void requireReserve() {
		if (!isReserve() || id == null) {
			throw new IllegalStateException("not a stored reservation");
		}
	}

}
