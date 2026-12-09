package com.miri.backend.contribution.domain;

import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원별 포인트 계정(설계 §5). 행은 MySQL upsert로 만들고(초기 잔액 0) 같은 트랜잭션에서 초기 지급 원장과 함께 5P로
 * 초기화한다. 저장 잔액은 이 계정 원장 delta의 합계이며 음수가 될 수 없다(DB CHECK와 {@link #apply}).
 *
 * <p>이 행의 {@code SELECT … FOR UPDATE}가 그 회원의 포인트 쓰기 전체를 직렬화한다.
 */
@Entity
@Table(name = "point_account")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PointAccount extends BaseTimeEntity {

	@Id
	@Column(name = "member_id")
	private Long memberId;

	@Column(name = "available_points", nullable = false)
	private long availablePoints;

	/** 원장 한 행의 delta를 저장 잔액에 반영한다. 잔액이 부족하면 409로 거부하며 호출자 트랜잭션이 롤백된다. */
	public void apply(PointLedger entry) {
		if (!entry.getAccountMemberId().equals(memberId)) {
			throw new IllegalArgumentException("ledger entry belongs to another account");
		}
		long next = availablePoints + entry.getDelta();
		if (next < 0) {
			throw new BusinessException(ErrorCode.INSUFFICIENT_CONTRIBUTION_POINTS);
		}
		availablePoints = next;
	}

}
