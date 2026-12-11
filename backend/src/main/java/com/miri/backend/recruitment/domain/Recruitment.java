package com.miri.backend.recruitment.domain;

import java.time.Instant;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;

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
 * 공동 주문 모집. 입력값은 {@link RecruitmentPolicy}로 검증한 뒤 전달한다.
 * 상태를 바꾸는 메서드는 모집글 행을 잠근 뒤 읽은 현재 시각을 받는다.
 */
@Entity
@Table(name = "recruitment")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Recruitment extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "host_id", nullable = false, updatable = false)
	private Member host;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "cafe_id", nullable = false)
	private Cafe cafe;

	@Column(nullable = false, length = 40)
	private String title;

	@Column(name = "pickup_place", nullable = false, length = 60)
	private String pickupPlace;

	/** 담당자가 정한 마감 시각. 수동 마감해도 바꾸지 않는다. */
	@Column(name = "deadline_at", nullable = false)
	private Instant deadlineAt;

	@Column(name = "expected_return_at", nullable = false)
	private Instant expectedReturnAt;

	@Column(name = "max_quantity", nullable = false)
	private int maxQuantity;

	/** 결제 필수 모집인지(결제 정책 2장). 생성 시점의 설정으로 정하고 바꾸지 않는다. false면 결제 규칙을 적용하지 않는다. */
	@Column(name = "payment_required", nullable = false, updatable = false)
	private boolean paymentRequired;

	/** 주문 품목 수량의 합. 참여·주문 Task가 같은 트랜잭션에서만 갱신한다. */
	@Column(name = "ordered_quantity", nullable = false)
	private int orderedQuantity;

	// MySQL에서 Hibernate의 기본 enum 매핑은 ENUM 타입이므로 V4의 VARCHAR + CHECK에 맞춘다.
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 20)
	private RecruitmentStatus status;

	@Column(name = "cancel_reason", length = 200)
	private @Nullable String cancelReason;

	@Column(name = "closed_at")
	private @Nullable Instant closedAt;

	/** 구매 시작·확정·완료 시각. 이 순서를 지키며 V6의 CHECK가 최종 방어선이다(구매 정책 보완 5). */
	@Column(name = "purchase_started_at")
	private @Nullable Instant purchaseStartedAt;

	@Column(name = "confirmed_at")
	private @Nullable Instant confirmedAt;

	/** 확정 경로와 분석 활용 여부. 확정 전에는 둘 다 null, 확정 시 함께 설정한다(V15 CHECK, Task 8-5b). */
	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "confirm_path", length = 12)
	private @Nullable ConfirmPath confirmPath;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "analysis_usage", length = 12)
	private @Nullable AnalysisUsage analysisUsage;

	@Column(name = "completed_at")
	private @Nullable Instant completedAt;

	@Column(name = "cancelled_at")
	private @Nullable Instant cancelledAt;

	/** 현재 공지 하나(NTC-05). 본문과 수정 시각은 함께 있거나 함께 없다(V7 CHECK). */
	@Column(name = "notice_body", length = 500)
	private @Nullable String noticeBody;

	@Column(name = "notice_updated_at")
	private @Nullable Instant noticeUpdatedAt;

	private Recruitment(Member host, Cafe cafe, RecruitmentContent content, boolean paymentRequired) {
		Assert.notNull(host, "host must not be null");
		this.host = host;
		this.orderedQuantity = 0;
		this.status = RecruitmentStatus.OPEN;
		this.paymentRequired = paymentRequired;
		apply(cafe, content);
	}

	/** 결제 없는 모집. 결제 도입 전과 같은 동작이다. */
	public static Recruitment create(Member host, Cafe cafe, RecruitmentContent content) {
		return new Recruitment(host, cafe, content, false);
	}

	public static Recruitment create(Member host, Cafe cafe, RecruitmentContent content, boolean paymentRequired) {
		return new Recruitment(host, cafe, content, paymentRequired);
	}

	/**
	 * 논리 상태. 저장 상태가 OPEN이어도 마감 시각에 도달했으면 CLOSED다. 상태 판정은 이 메서드에서만 한다.
	 */
	public RecruitmentStatus statusAt(Instant now) {
		if (status == RecruitmentStatus.OPEN && !now.isBefore(deadlineAt)) {
			return RecruitmentStatus.CLOSED;
		}
		return status;
	}

	/**
	 * 실제 마감 시각. 저장된 값이 없고 시간 마감이면 마감 시각이다.
	 */
	public @Nullable Instant closedAtView(Instant now) {
		if (closedAt != null) {
			return closedAt;
		}
		if (status == RecruitmentStatus.OPEN && statusAt(now) == RecruitmentStatus.CLOSED) {
			return deadlineAt;
		}
		return null;
	}

	public boolean isHostedBy(Long memberId) {
		// 지연 로딩 프록시의 ID는 초기화 없이 읽는다.
		return host.getId().equals(memberId);
	}

	public void requireOpen(Instant now) {
		if (statusAt(now) != RecruitmentStatus.OPEN) {
			throw new BusinessException(ErrorCode.RECRUITMENT_NOT_OPEN);
		}
	}

	/**
	 * 호출 전에 {@link #requireOpen}과 수정 제한을 검사해야 한다.
	 */
	public void update(Cafe cafe, RecruitmentContent content) {
		apply(cafe, content);
	}

	/**
	 * 주문 변경 후의 전체 주문 수량을 반영한다. 모집글 행을 잠근 트랜잭션에서 품목 변경과 함께 호출한다(I3).
	 * 정원을 넘으면 거부하며, DB CHECK는 이 검사가 누락됐을 때의 최종 방어선이다.
	 */
	public void changeOrderedQuantity(int orderedQuantity) {
		Assert.isTrue(orderedQuantity >= 0, "orderedQuantity must not be negative");
		if (orderedQuantity > maxQuantity) {
			throw new BusinessException(ErrorCode.ORDER_QUANTITY_EXCEEDED);
		}
		this.orderedQuantity = orderedQuantity;
	}

	public void close(Instant now) {
		requireOpen(now);
		this.status = RecruitmentStatus.CLOSED;
		this.closedAt = now;
	}

	public void cancel(String reason, Instant now) {
		Assert.hasText(reason, "reason must not be blank");
		RecruitmentStatus current = statusAt(now);
		if (current != RecruitmentStatus.OPEN && current != RecruitmentStatus.CLOSED) {
			throw new BusinessException(ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED);
		}
		if (status == RecruitmentStatus.OPEN && current == RecruitmentStatus.CLOSED) {
			// 성공하는 전이에서 시간 마감을 함께 기록한다.
			this.closedAt = deadlineAt;
		}
		this.status = RecruitmentStatus.CANCELLED;
		this.cancelReason = reason;
		this.cancelledAt = now;
	}

	/**
	 * CLOSED → PURCHASING(구매 정책 3장). 시간 마감이면 마감 기록을 함께 남긴다.
	 * 상태를 먼저 검사하므로 담당자 외 참여자 여부는 상태가 맞을 때만 의미가 있다.
	 */
	public void startPurchase(Instant now, boolean hasOtherParticipants) {
		if (statusAt(now) != RecruitmentStatus.CLOSED) {
			throw new BusinessException(ErrorCode.RECRUITMENT_NOT_CLOSED);
		}
		if (!hasOtherParticipants) {
			throw new BusinessException(ErrorCode.NO_OTHER_PARTICIPANTS);
		}
		if (status == RecruitmentStatus.OPEN) {
			this.closedAt = deadlineAt;
		}
		this.status = RecruitmentStatus.PURCHASING;
		this.purchaseStartedAt = now;
	}

	public void requirePurchasing(Instant now) {
		if (statusAt(now) != RecruitmentStatus.PURCHASING) {
			throw new BusinessException(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		}
	}

	/**
	 * PURCHASING → CANCELLED. 호출 전에 기록된 실제 구매가 없고 담당자가 미구매를 확인했는지 검사해야 한다(구매 정책 9장).
	 * 구매 시작 시각은 남긴다.
	 */
	public void cancelPurchasing(String reason, Instant now) {
		Assert.hasText(reason, "reason must not be blank");
		if (statusAt(now) != RecruitmentStatus.PURCHASING) {
			throw new BusinessException(ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED);
		}
		this.status = RecruitmentStatus.CANCELLED;
		this.cancelReason = reason;
		this.cancelledAt = now;
	}

	/**
	 * PURCHASING → PURCHASE_CONFIRMED. 확정 조건은 호출 전에 검사해야 한다(구매 정책 8장).
	 * 확정 시각은 구매 시작 시각 이후여야 한다(보완 5). 잠금 뒤의 서버 시각이라 어기면 불변식 위반이다(J5).
	 */
	public void confirmPurchase(Instant now) {
		requirePurchasing(now);
		Assert.state(purchaseStartedAt != null && !now.isBefore(purchaseStartedAt),
				"confirmedAt must not precede purchaseStartedAt");
		this.status = RecruitmentStatus.PURCHASE_CONFIRMED;
		this.confirmedAt = now;
	}

	/**
	 * 확정 트랜잭션에서 {@link #confirmPurchase} 직후 한 번 기록한다. AI 활용 확정은 {@code AI_ASSISTED + USED}, 수동 확정은
	 * {@code MANUAL + NO_RECEIPT|NOT_USED}다(계약서 §1). 확정 이후에는 바꾸지 않는다(요구사항 5.2).
	 */
	public void recordConfirmSummary(ConfirmPath path, AnalysisUsage usage) {
		Assert.state(status == RecruitmentStatus.PURCHASE_CONFIRMED && confirmPath == null && analysisUsage == null,
				"Confirm summary is recorded once at confirmation");
		Assert.isTrue((path == ConfirmPath.AI_ASSISTED) == (usage == AnalysisUsage.USED),
				"Only AI-assisted confirmation uses the analysis");
		this.confirmPath = path;
		this.analysisUsage = usage;
	}

	/** PURCHASE_CONFIRMED → COMPLETED(구매 정책 8.1). 완료 시각은 확정 시각 이후여야 한다(보완 5, J5). */
	public void complete(Instant now) {
		if (statusAt(now) != RecruitmentStatus.PURCHASE_CONFIRMED) {
			throw new BusinessException(ErrorCode.PURCHASE_NOT_CONFIRMED);
		}
		Assert.state(confirmedAt != null && !now.isBefore(confirmedAt), "completedAt must not precede confirmedAt");
		this.status = RecruitmentStatus.COMPLETED;
		this.completedAt = now;
	}

	/** 구매 결과와 금액이 확정된 상태. 참여자에게 구매 결과를 공개한다(권한표 5장). */
	public boolean isPurchaseConfirmed() {
		return status == RecruitmentStatus.PURCHASE_CONFIRMED || status == RecruitmentStatus.COMPLETED;
	}

	/** 완료·취소된 모집은 공지와 복귀 시각을 바꿀 수 없다(NTC-04, 권한표 9.1, H5). */
	public void requireNotEnded(Instant now) {
		RecruitmentStatus current = statusAt(now);
		if (current == RecruitmentStatus.COMPLETED || current == RecruitmentStatus.CANCELLED) {
			throw new BusinessException(ErrorCode.RECRUITMENT_ENDED);
		}
	}

	/** 공지를 교체한다. 같은 내용이어도 수정 시각을 갱신한다(K6). 내용은 {@link RecruitmentPolicy#notice}로 검증한 값이다. */
	public void updateNotice(String body, Instant now) {
		Assert.hasText(body, "body must not be blank");
		requireNotEnded(now);
		this.noticeBody = body;
		this.noticeUpdatedAt = now;
	}

	/**
	 * 예상 복귀 시각을 바꾼다(H6, H7). 잠금 뒤의 현재 시각으로 논리 상태를 정하고 그에 맞는 범위를 검사한다.
	 * OPEN은 수정 API와 같은 R2 규칙이고, 마감 이후는 실제 마감 시각(수동 마감은 closed_at, 시간 마감은 deadline_at) 기준이다.
	 * 상태 전이가 아니므로 시간 마감을 기록하지 않는다.
	 */
	public void changeExpectedReturn(Instant expectedReturnAt, Instant now) {
		requireNotEnded(now);
		if (statusAt(now) == RecruitmentStatus.OPEN) {
			RecruitmentPolicy.expectedReturn(deadlineAt, expectedReturnAt);
		}
		else {
			Instant actualClosedAt = closedAtView(now);
			Assert.state(actualClosedAt != null, "closed recruitment must have an actual close time");
			RecruitmentPolicy.expectedReturnAfterClose(actualClosedAt, expectedReturnAt, now);
		}
		this.expectedReturnAt = expectedReturnAt;
	}

	private void apply(Cafe cafe, RecruitmentContent content) {
		Assert.notNull(cafe, "cafe must not be null");
		Assert.notNull(content, "content must not be null");
		this.cafe = cafe;
		this.title = content.title();
		this.pickupPlace = content.pickupPlace();
		this.deadlineAt = content.deadlineAt();
		this.expectedReturnAt = content.expectedReturnAt();
		this.maxQuantity = content.maxQuantity();
	}

}
