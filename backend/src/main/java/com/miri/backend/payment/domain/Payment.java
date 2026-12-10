package com.miri.backend.payment.domain;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.member.domain.Member;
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
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 결제 시도(설계서 5.1, 6장). 결제창을 열 때마다 하나 생긴다.
 *
 * <p>상태를 바꾸는 메서드는 모집글 행을 잠근 트랜잭션 안에서만 호출한다. PG 호출은 트랜잭션 밖에서 하고, 그 결과를 반영할 때는
 * 호출 전에 현재 상태를 확인한다(결제 정책 7장). 허용되지 않는 전이는 프로그래밍 오류로 보고 {@link IllegalStateException}을 던진다.
 *
 * <p>V9의 생성 컬럼 {@code active_member_id}는 매핑하지 않는다. 같은 판정을 {@link #isActive()}로 계산한다.
 */
@Entity
@Table(name = "payment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment extends BaseTimeEntity {

	private static final int MAX_PAYMENT_KEY_LENGTH = 200;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "recruitment_id", nullable = false, updatable = false)
	private Recruitment recruitment;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id", nullable = false, updatable = false)
	private Member member;

	@Column(name = "order_id", nullable = false, updatable = false, length = 64)
	private String orderId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, updatable = false, length = 8)
	private PaymentProvider provider;

	/** 서버가 결제 준비 시 계산한 금액. 100~1,000,000원(D15). */
	@Column(nullable = false, updatable = false)
	private int amount;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "order_fingerprint", nullable = false, updatable = false, length = 32)
	private byte[] orderFingerprint;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 12)
	private PaymentStatus status;

	@Column(name = "payment_key", length = MAX_PAYMENT_KEY_LENGTH)
	private @Nullable String paymentKey;

	/** 승인 요청과 재요청에 항상 같은 값을 쓴다. 키를 바꿔 재시도하지 않는다. */
	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "confirm_idempotency_key", nullable = false, updatable = false, length = 16)
	private UUID confirmIdempotencyKey;

	@Column(length = 20)
	private @Nullable String method;

	/** 승인 응답의 isPartialCancelable. 부분 취소 가능 여부는 카드 종류가 아니라 이 값으로 판단한다(D7). */
	@Column(name = "partial_cancelable")
	private @Nullable Boolean partialCancelable;

	@Column(name = "failure_code", length = 64)
	private @Nullable String failureCode;

	/** PENDING과 DONE 환불 금액의 합. */
	@Column(name = "refund_reserved_amount", nullable = false)
	private int refundReservedAmount;

	/** DONE 환불 금액의 합. */
	@Column(name = "refunded_amount", nullable = false)
	private int refundedAmount;

	@Column(name = "confirm_started_at")
	private @Nullable Instant confirmStartedAt;

	@Column(name = "approved_at")
	private @Nullable Instant approvedAt;

	@Column(name = "failed_at")
	private @Nullable Instant failedAt;

	private Payment(Recruitment recruitment, Member member, String orderId, PaymentProvider provider, int amount,
			byte[] orderFingerprint) {
		Assert.notNull(recruitment, "recruitment must not be null");
		Assert.notNull(member, "member must not be null");
		Assert.hasText(orderId, "orderId must not be empty");
		Assert.notNull(provider, "provider must not be null");
		Assert.isTrue(orderFingerprint != null && orderFingerprint.length == 32, "fingerprint must be 32 bytes");
		this.recruitment = recruitment;
		this.member = member;
		this.orderId = orderId;
		this.provider = provider;
		this.amount = PaymentPolicy.requireAmount(amount);
		this.orderFingerprint = orderFingerprint.clone();
		this.status = PaymentStatus.READY;
		this.confirmIdempotencyKey = UUID.randomUUID();
	}

	/** 결제 준비. 금액이 100~1,000,000원 밖이면 409 {@code PAYMENT_AMOUNT_OUT_OF_RANGE}. */
	public static Payment ready(Recruitment recruitment, Member member, PaymentProvider provider, int amount,
			byte[] orderFingerprint) {
		return new Payment(recruitment, member, PaymentPolicy.newOrderId(), provider, amount, orderFingerprint);
	}

	/** READY이고 준비 후 30분이 지났는지. 저장하지 않고 계산한다. */
	public boolean isReadyExpiredAt(Instant now) {
		Instant createdAt = getCreatedAt();
		return status == PaymentStatus.READY && createdAt != null
				&& !now.isBefore(createdAt.plus(PaymentPolicy.READY_TTL));
	}

	public boolean matchesOrder(byte[] currentFingerprint) {
		return java.security.MessageDigest.isEqual(orderFingerprint, currentFingerprint);
	}

	/** 승인 선점(READY → CONFIRMING). 이 변경을 커밋한 뒤에 PG 승인을 호출한다. */
	public void startConfirming(String paymentKey, Instant now) {
		requireStatus(PaymentStatus.READY);
		Assert.notNull(now, "now must not be null");
		if (paymentKey == null || paymentKey.isEmpty() || paymentKey.length() > MAX_PAYMENT_KEY_LENGTH
				|| !paymentKey.chars().allMatch(c -> c > 0x20 && c < 0x7f)) {
			throw new IllegalArgumentException("paymentKey must be 1-200 visible ASCII characters");
		}
		this.paymentKey = paymentKey;
		this.confirmStartedAt = now;
		this.status = PaymentStatus.CONFIRMING;
	}

	/** PG 승인 확인(CONFIRMING → PAID). PG가 돌려준 금액은 저장 금액과 같아야 한다. */
	public void markPaid(int approvedAmount, Instant approvedAt, @Nullable String method, boolean partialCancelable) {
		requireStatus(PaymentStatus.CONFIRMING);
		Assert.notNull(approvedAt, "approvedAt must not be null");
		if (approvedAmount != amount) {
			throw new IllegalArgumentException("approved amount differs from the stored amount");
		}
		this.approvedAt = approvedAt;
		this.method = method;
		this.partialCancelable = partialCancelable;
		this.status = PaymentStatus.PAID;
	}

	/** 승인되지 않고 끝남(READY·CONFIRMING → FAILED). */
	public void markFailed(String failureCode, Instant now) {
		if (status != PaymentStatus.READY && status != PaymentStatus.CONFIRMING) {
			throw new IllegalStateException("payment cannot fail from " + status);
		}
		Assert.hasText(failureCode, "failureCode must not be empty");
		Assert.isTrue(failureCode.length() <= 64, "failureCode is too long");
		Assert.notNull(now, "now must not be null");
		this.failureCode = failureCode;
		this.failedAt = now;
		this.status = PaymentStatus.FAILED;
	}

	/**
	 * 모집·회원당 하나만 있을 수 있는 유효 결제인지. V9 생성 컬럼과 같은 식이다. 주문 잠금 판정에도 쓴다(D5).
	 * 환불 완료 금액 기준이므로 취소가 완료로 확인되기 전까지는 계속 유효하다.
	 */
	public boolean isActive() {
		return status == PaymentStatus.CONFIRMING || (status == PaymentStatus.PAID && refundedAmount < amount);
	}

	/** 아직 환불을 예약하지 않은 금액. */
	public int refundableAmount() {
		return status == PaymentStatus.PAID ? amount - refundReservedAmount : 0;
	}

	public boolean hasPendingRefund() {
		return refundReservedAmount > refundedAmount;
	}

	/** 환불 예약. {@link PaymentCancel}이 생성될 때만 호출한다. */
	void reserveRefund(int refundAmount) {
		requireStatus(PaymentStatus.PAID);
		if (refundAmount < 1 || refundAmount > refundableAmount()) {
			throw new IllegalArgumentException("refund must be between 1 and the refundable amount");
		}
		this.refundReservedAmount += refundAmount;
	}

	/** 예약한 환불의 완료 확인. */
	void completeRefund(int refundAmount) {
		if (refundAmount < 1 || refundedAmount + refundAmount > refundReservedAmount) {
			throw new IllegalStateException("refund completion exceeds the reserved amount");
		}
		this.refundedAmount += refundAmount;
	}

	/** 예약한 환불이 실패로 끝나 예약을 되돌린다. */
	void releaseRefund(int refundAmount) {
		if (refundAmount < 1 || refundReservedAmount - refundAmount < refundedAmount) {
			throw new IllegalStateException("released refund exceeds the pending amount");
		}
		this.refundReservedAmount -= refundAmount;
	}

	private void requireStatus(PaymentStatus expected) {
		if (status != expected) {
			throw new IllegalStateException("payment must be " + expected + " but was " + status);
		}
	}

}
