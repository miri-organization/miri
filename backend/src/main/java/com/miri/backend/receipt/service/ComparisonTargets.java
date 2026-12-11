package com.miri.backend.receipt.service;

import java.util.Optional;
import java.util.Set;

import com.miri.backend.recruitment.domain.Recruitment;

/**
 * 영수증 비교 대상 참여자 범위(Task 9 결제 통합 지점).
 *
 * <p>일반 모집은 마감 주문 원본 전체가 비교 대상이다. 결제 필수 모집은 구매 시작 때 확정된 구매 대상만 비교하고, 미결제 등으로
 * 제외된 참여자의 주문은 영수증 부족분으로 판단하지 않는다. 구매 대상 판정은 결제 모듈의 규칙(Task 9 {@code PurchaseTargets})을
 * 그대로 쓴다.
 */
public interface ComparisonTargets {

	/**
	 * 비교 대상 회원 ID. 빈 Optional이면 마감 주문 전체가 대상이다. 모집 잠금을 얻은 트랜잭션 안에서 호출한다.
	 */
	Optional<Set<Long>> purchaseTargetMemberIds(Recruitment recruitment);

}
