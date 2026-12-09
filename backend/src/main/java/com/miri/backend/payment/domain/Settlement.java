package com.miri.backend.payment.domain;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.recruitment.domain.Recruitment;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 모의 정산 몫(설계서 5.3). 구매 확정 시 요청 금액이 있는 결제 참여자마다 하나 생긴다. 실제 지급은 하지 않는다.
 *
 * <p>모집은 결제에서 도출한다({@link #getRecruitment()}). 별도 모집 컬럼이 없어 결제와 다른 모집에 연결될 수 없다.
 *
 * <p>완료(RELEASED)는 참여자의 수령 확인과 필요한 환불의 완료가 모두 있어야 한다(D20). 필요한 환불은
 * {@code 결제 금액 − 정산 금액}이며, 완료 여부는 호출자가 넘기는 값이 아니라 결제의 실제 환불 누계로 판단한다
 * ({@link #isRequiredRefundCompleted()}). 환불 거래가 PENDING이면 예약 누계가 완료 누계보다 크고, FAILED이면 예약이 풀려
 * 완료 누계가 필요 금액에 못 미치므로 어느 경우든 완료되지 않는다. 수령 확인이 없으면 대기를 유지하며 시간 경과로 바뀌지 않는다(D8).
 * 미수령 신고는 그 몫만 보류하고 분쟁 해결 기능은 없다(D9).
 *
 * <p>환불 실패 보류({@link #holdForRefundFailure})의 호출과, 정산 이후 같은 결제에 새 환불을 만들지 않는 것은 서비스의 책임이다.
 */
@Entity
@Table(name = "settlement")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Settlement extends BaseTimeEntity {

	private static final int MAX_ISSUE_REASON_LENGTH = 100;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "payment_id", nullable = false, updatable = false)
	private Payment payment;

	/** 요청 금액과 같다. 100원 미만일 수 있다. */
	@Column(nullable = false, updatable = false)
	private int amount;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 10)
	private SettlementStatus status;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "hold_reason", length = 20)
	private @Nullable SettlementHoldReason holdReason;

	@Column(name = "issue_reason", length = MAX_ISSUE_REASON_LENGTH)
	private @Nullable String issueReason;

	@Column(name = "received_at")
	private @Nullable Instant receivedAt;

	@Column(name = "held_at")
	private @Nullable Instant heldAt;

	@Column(name = "released_at")
	private @Nullable Instant releasedAt;

	private Settlement(Payment payment, int amount) {
		Assert.notNull(payment, "payment must not be null");
		if (payment.getStatus() != PaymentStatus.PAID) {
			throw new IllegalStateException("settlement requires a PAID payment");
		}
		if (amount < 1 || amount > payment.getAmount()) {
			throw new IllegalArgumentException("settlement must be between 1 and the paid amount");
		}
		// 결제 = 정산 + 환불이어야 하므로 이미 예약된 환불이 필요 환불(결제 − 정산)을 넘으면 정산을 만들 수 없다.
		if (payment.getRefundReservedAmount() > payment.getAmount() - amount) {
			throw new IllegalStateException("reserved refunds exceed the paid amount minus the settlement");
		}
		this.payment = payment;
		this.amount = amount;
		this.status = SettlementStatus.WAITING;
	}

	/**
	 * 구매 확정 시 정산 대기 생성. 금액은 그 참여자의 확정된 요청 금액이다. 차액 환불은 같은 트랜잭션에서 먼저 예약한다.
	 */
	public static Settlement waiting(Payment payment, int requestedAmount) {
		return new Settlement(payment, requestedAmount);
	}

	/** 결제에서 도출한 모집. */
	public Recruitment getRecruitment() {
		return payment.getRecruitment();
	}

	/** 정산이 완료되려면 환불돼야 하는 금액(결제 금액 − 정산 금액). */
	public int requiredRefundAmount() {
		return payment.getAmount() - amount;
	}

	/**
	 * 필요한 환불이 PG 응답·조회로 모두 완료 확인됐는지(D20). 완료 누계가 필요 금액과 같고 진행 중(PENDING) 환불이 없어야 한다.
	 */
	public boolean isRequiredRefundCompleted() {
		int required = requiredRefundAmount();
		return payment.getRefundedAmount() == required && payment.getRefundReservedAmount() == required;
	}

	/**
	 * 참여자 수령 확인(A7). 대기, 미수령 신고 보류, 환불 실패 보류에서 가능하다. 수령 시각은 최초 확인 때 한 번만 기록하며 다시
	 * 확인하면 409 {@code PICKUP_ALREADY_CONFIRMED}로 아무것도 바꾸지 않는다. 수령 사실은 환불 상태와 독립이다. 필요한 환불이
	 * 완료됐으면 바로 모의 정산 완료, 아니면 대기로 남는다. 환불 실패 보류에서는 수령 시각만 기록하고 보류를 유지한다.
	 */
	public void confirmReceipt(Instant now) {
		Assert.notNull(now, "now must not be null");
		if (receivedAt != null) {
			throw new BusinessException(ErrorCode.PICKUP_ALREADY_CONFIRMED);
		}
		if (status == SettlementStatus.RELEASED) {
			throw new BusinessException(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}
		this.receivedAt = now;
		if (holdReason == SettlementHoldReason.REFUND_INCOMPLETE) {
			return;
		}
		this.holdReason = null;
		this.issueReason = null;
		this.heldAt = null;
		this.status = SettlementStatus.WAITING;
		releaseIfReady(now);
	}

	/** 미수령 신고. 수령 확인 전의 대기 상태에서만 가능하다. */
	public void reportNonReceipt(String reason, Instant now) {
		Assert.notNull(now, "now must not be null");
		if (status != SettlementStatus.WAITING || receivedAt != null) {
			throw new BusinessException(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}
		this.issueReason = issueReason(reason);
		this.holdReason = SettlementHoldReason.NON_RECEIPT;
		this.heldAt = now;
		this.status = SettlementStatus.ON_HOLD;
	}

	/**
	 * 이 결제의 환불 결과를 반영한 뒤 호출한다. 수령 확인이 있고 필요한 환불이 실제로 완료됐을 때만 모의 정산 완료가 된다.
	 */
	public void onRefundStateChanged(Instant now) {
		Assert.notNull(now, "now must not be null");
		releaseIfReady(now);
	}

	/** 이 결제의 필요한 환불이 확정 실패로 끝남. 완료 전이면 보류한다. */
	public void holdForRefundFailure(Instant now) {
		Assert.notNull(now, "now must not be null");
		if (status == SettlementStatus.RELEASED) {
			throw new IllegalStateException("released settlement cannot have a failed refund");
		}
		this.holdReason = SettlementHoldReason.REFUND_INCOMPLETE;
		this.heldAt = now;
		this.status = SettlementStatus.ON_HOLD;
	}

	private void releaseIfReady(Instant now) {
		if (status == SettlementStatus.WAITING && receivedAt != null && isRequiredRefundCompleted()) {
			this.releasedAt = now;
			this.status = SettlementStatus.RELEASED;
		}
	}

	/** 앞뒤 공백 제거 후 1~100자, 줄바꿈(LF·CR·U+2028·U+2029)과 제어 문자 불가. 구매 정책 G7과 같은 규칙이다. */
	public static String issueReason(@Nullable String reason) {
		if (reason == null || reason.chars().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
			throw new BusinessException(ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		}
		String trimmed = reason.strip();
		int length = trimmed.codePointCount(0, trimmed.length());
		if (length < 1 || length > MAX_ISSUE_REASON_LENGTH) {
			throw new BusinessException(ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		}
		return trimmed;
	}

}
