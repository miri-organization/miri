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
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 모의 정산 몫(설계서 5.3). 구매 확정 시 요청 금액이 있는 결제 참여자마다 하나 생긴다. 실제 지급은 하지 않는다.
 *
 * <p>완료(RELEASED)는 참여자의 수령 확인과 이 결제의 환불 완료가 모두 있어야 한다(D20). 수령 확인이 없으면 대기를 유지하며
 * 시간 경과로 바뀌지 않는다(D8). 미수령 신고는 그 몫만 보류하고 분쟁 해결 기능은 없다(D9).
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

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "recruitment_id", nullable = false, updatable = false)
	private Recruitment recruitment;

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

	private Settlement(Recruitment recruitment, Payment payment, int amount) {
		Assert.notNull(recruitment, "recruitment must not be null");
		Assert.notNull(payment, "payment must not be null");
		if (payment.getStatus() != PaymentStatus.PAID) {
			throw new IllegalStateException("settlement requires a PAID payment");
		}
		if (amount < 1 || amount > payment.getAmount()) {
			throw new IllegalArgumentException("settlement must be between 1 and the paid amount");
		}
		this.recruitment = recruitment;
		this.payment = payment;
		this.amount = amount;
		this.status = SettlementStatus.WAITING;
	}

	/** 구매 확정 시 정산 대기 생성. 금액은 그 참여자의 확정된 요청 금액이다. */
	public static Settlement waiting(Recruitment recruitment, Payment payment, int requestedAmount) {
		return new Settlement(recruitment, payment, requestedAmount);
	}

	/**
	 * 참여자 수령 확인. 대기 또는 미수령 신고 보류에서 가능하다. 환불이 모두 완료됐으면 바로 모의 정산 완료, 아니면 대기로 남는다.
	 * 환불 실패 보류에서는 수령 시각만 기록하고 보류를 유지한다.
	 */
	public void confirmReceipt(Instant now, boolean refundsComplete) {
		if (status == SettlementStatus.RELEASED || receivedAt != null) {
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
		releaseIfReady(now, refundsComplete);
	}

	/** 미수령 신고. 수령 확인 전의 대기 상태에서만 가능하다. */
	public void reportNonReceipt(String reason, Instant now) {
		if (status != SettlementStatus.WAITING || receivedAt != null) {
			throw new BusinessException(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}
		this.issueReason = issueReason(reason);
		this.holdReason = SettlementHoldReason.NON_RECEIPT;
		this.heldAt = now;
		this.status = SettlementStatus.ON_HOLD;
	}

	/** 이 결제의 마지막 환불이 완료로 확인됐을 때 호출한다. 수령 확인이 있으면 모의 정산 완료가 된다. */
	public void onRefundsCompleted(Instant now) {
		releaseIfReady(now, true);
	}

	/** 이 결제의 환불이 실패로 끝남. 완료 전이면 보류한다. */
	public void holdForRefundFailure(Instant now) {
		if (status == SettlementStatus.RELEASED) {
			throw new IllegalStateException("released settlement cannot have a failed refund");
		}
		this.holdReason = SettlementHoldReason.REFUND_INCOMPLETE;
		this.heldAt = now;
		this.status = SettlementStatus.ON_HOLD;
	}

	private void releaseIfReady(Instant now, boolean refundsComplete) {
		if (status == SettlementStatus.WAITING && receivedAt != null && refundsComplete) {
			this.releasedAt = now;
			this.status = SettlementStatus.RELEASED;
		}
	}

	/** 앞뒤 공백 제거 후 1~100자, 줄바꿈(LF·CR·U+2028·U+2029)과 제어 문자 불가. 구매 정책 G7과 같은 규칙이다. */
	static String issueReason(@Nullable String reason) {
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
