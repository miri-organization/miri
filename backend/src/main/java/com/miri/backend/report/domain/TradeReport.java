package com.miri.backend.report.domain;

import java.time.Instant;

import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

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
 * 일반 거래 신고(Task 10-3). 양수 정산 몫 한 건의 담당자·참여자 사이에서 신고자 방향당 하나다(V13 유일 제약). 접수만 하며
 * 수정·삭제하지 않는다. 연관은 ID로만 둔다. 거래 당사자 검증은 {@code TradeReportService}가 모집 행 잠금 뒤 한다.
 */
@Entity
@Immutable
@Table(name = "trade_report")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TradeReport {

	public static final int MAX_DETAIL_LENGTH = 300;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "settlement_id", nullable = false, updatable = false)
	private Long settlementId;

	@Column(name = "reporter_id", nullable = false, updatable = false)
	private Long reporterId;

	@Column(name = "reported_id", nullable = false, updatable = false)
	private Long reportedId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "reason_code", nullable = false, updatable = false, length = 24)
	private TradeReportReason reason;

	@Column(nullable = false, updatable = false, length = MAX_DETAIL_LENGTH)
	private String detail;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	private TradeReport(Long settlementId, Long reporterId, Long reportedId, TradeReportReason reason, String detail,
			Instant createdAt) {
		Assert.isTrue(!reporterId.equals(reportedId), "reporter and reported must differ");
		this.settlementId = settlementId;
		this.reporterId = reporterId;
		this.reportedId = reportedId;
		this.reason = reason;
		this.detail = detail;
		this.createdAt = createdAt;
	}

	/** {@code detail}은 {@link #detail(String)}로 검증한 값이다. */
	public static TradeReport submit(Long settlementId, Long reporterId, Long reportedId, TradeReportReason reason,
			String detail, Instant now) {
		return new TradeReport(settlementId, reporterId, reportedId, reason, detail, now);
	}

	/**
	 * 앞뒤 공백 제거 후 1~300자(코드 포인트), 줄바꿈(LF·CR·U+2028·U+2029)과 제어 문자 불가. 미수령 사유(A8)·미구매 사유(G7)와 같은
	 * 규칙이며 위반은 400 {@code INVALID_INPUT}이다(설계 §6). 저장·표시는 일반 텍스트다.
	 */
	public static String detail(@Nullable String detail) {
		if (detail == null || detail.chars().anyMatch(c -> Character.isISOControl(c) || c == 0x2028 || c == 0x2029)) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		String trimmed = detail.strip();
		int length = trimmed.codePointCount(0, trimmed.length());
		if (length < 1 || length > MAX_DETAIL_LENGTH) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return trimmed;
	}

}
