package com.miri.backend.payment.domain;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;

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
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 환불 거래(설계서 5.2). PG 취소 요청 하나와 대응하며 고정 멱등키를 쓴다.
 *
 * <p>생성과 결과 반영은 결제의 환불 금액 컬럼을 함께 바꾼다. 반영 메서드는 PENDING일 때만 호출하며, 서비스는 PG 응답이나 조회 결과를
 * 받은 뒤 현재 상태를 확인하고 호출한다. 행마다 독립 트랜잭션으로 반영하므로 다른 환불의 실패가 이 행을 되돌리지 않는다(결제 정책 5장).
 */
@Entity
@Table(name = "payment_cancel")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PaymentCancel extends BaseTimeEntity {

	/** {@code isPartialCancelable = false}라 PG를 호출하지 않고 실패로 기록할 때의 오류 코드(D7). */
	public static final String NOT_PARTIAL_CANCELABLE = "NOT_PARTIAL_CANCELABLE";

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "payment_id", nullable = false, updatable = false)
	private Payment payment;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "reason_type", nullable = false, updatable = false, length = 24)
	private PaymentCancelReason reasonType;

	@Column(nullable = false, updatable = false)
	private int amount;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "idempotency_key", nullable = false, updatable = false, length = 16)
	private UUID idempotencyKey;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 8)
	private PaymentCancelStatus status;

	/** PG 호출 횟수. 재동기화 때마다 늘어난다. */
	@Column(nullable = false, columnDefinition = "INT UNSIGNED")
	private long attempts;

	@Column(name = "last_error_code", length = 64)
	private @Nullable String lastErrorCode;

	@Column(name = "transaction_key", length = 64)
	private @Nullable String transactionKey;

	@Column(name = "canceled_at")
	private @Nullable Instant canceledAt;

	private PaymentCancel(Payment payment, PaymentCancelReason reasonType, int amount, PaymentCancelStatus status) {
		Assert.notNull(payment, "payment must not be null");
		Assert.notNull(reasonType, "reasonType must not be null");
		this.payment = payment;
		this.reasonType = reasonType;
		this.amount = amount;
		this.status = status;
		this.idempotencyKey = UUID.randomUUID();
	}

	/** 환불 예약. 결제의 예약 금액을 함께 늘린다. 커밋한 뒤에 PG 취소를 호출한다. */
	public static PaymentCancel request(Payment payment, PaymentCancelReason reasonType, int amount) {
		payment.reserveRefund(amount);
		return new PaymentCancel(payment, reasonType, amount, PaymentCancelStatus.PENDING);
	}

	/**
	 * 부분 취소가 불가능한 결제의 차액 환불(D7). PG를 호출하지 않고 실패로 기록하며 예약 금액을 늘리지 않는다.
	 * 해당 정산 몫은 {@code REFUND_INCOMPLETE}로 보류해야 한다.
	 */
	public static PaymentCancel rejectedPartialCancel(Payment payment, PaymentCancelReason reasonType, int amount) {
		if (!Boolean.FALSE.equals(payment.getPartialCancelable())) {
			throw new IllegalStateException("partial cancel is available for this payment");
		}
		if (amount < 1 || amount >= payment.refundableAmount()) {
			throw new IllegalArgumentException("only a partial refund can be rejected without calling the PG");
		}
		PaymentCancel cancel = new PaymentCancel(payment, reasonType, amount, PaymentCancelStatus.FAILED);
		cancel.lastErrorCode = NOT_PARTIAL_CANCELABLE;
		return cancel;
	}

	public boolean isPending() {
		return status == PaymentCancelStatus.PENDING;
	}

	/** PG 호출 시도를 기록한다. 결과가 미확정이면 PENDING을 유지한다. */
	public void recordAttempt(@Nullable String errorCode) {
		requirePending();
		this.attempts++;
		this.lastErrorCode = errorCode;
	}

	/** PG 응답이나 조회의 balanceAmount·cancels[]로 완료가 확인됨(D20). 상태값만으로 호출하지 않는다. */
	public void markDone(String transactionKey, Instant canceledAt) {
		requirePending();
		Assert.hasText(transactionKey, "transactionKey must not be empty");
		payment.completeRefund(amount);
		this.transactionKey = transactionKey;
		this.canceledAt = canceledAt;
		this.status = PaymentCancelStatus.DONE;
	}

	/** 확정 오류. 예약 금액을 되돌리고 정산을 보류하게 한다. */
	public void markFailed(String errorCode) {
		requirePending();
		Assert.hasText(errorCode, "errorCode must not be empty");
		payment.releaseRefund(amount);
		this.lastErrorCode = errorCode;
		this.status = PaymentCancelStatus.FAILED;
	}

	private void requirePending() {
		if (status != PaymentCancelStatus.PENDING) {
			throw new IllegalStateException("refund must be PENDING but was " + status);
		}
	}

}
