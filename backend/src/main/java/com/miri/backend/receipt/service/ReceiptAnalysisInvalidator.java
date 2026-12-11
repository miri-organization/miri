package com.miri.backend.receipt.service;

import java.time.Instant;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;

import lombok.RequiredArgsConstructor;

/**
 * 진행 중인 분석의 무효화(계약서 §5 상태 관계). 이미지 교체, 구매 확정, 구매 진행 중 취소가 자기 트랜잭션 안에서 모집 잠금을 얻은
 * 뒤 호출한다. 이미 끝난 시도와 이전 성공본은 바꾸지 않는다. 무효화된 시도의 늦은 결과는 실행 중이 아니므로 반영되지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisInvalidator {

	private final ReceiptRepository receipts;

	private final ReceiptAnalysisRepository analyses;

	/** 영수증의 진행 중 시도를 무효화한다. 호출하는 쪽이 같은 모집 잠금을 가진 트랜잭션이어야 한다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void invalidateActive(long receiptId, ReceiptAnalysis.InvalidationCode code, Instant now) {
		analyses.findByActiveReceiptId(receiptId).ifPresent(active -> active.invalidate(code, now));
	}

	/** 구매가 확정되거나 구매 진행 중에 취소된 모집의 진행 중 시도를 {@code PURCHASE_ENDED}로 끝낸다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public void onPurchaseEnded(long recruitmentId, Instant now) {
		receipts.findByRecruitmentId(recruitmentId).ifPresent(receipt ->
				invalidateActive(receipt.getId(), ReceiptAnalysis.InvalidationCode.PURCHASE_ENDED, now));
	}

}
