package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.receipt.ReceiptAnalysisProperties;
import com.miri.backend.receipt.ReceiptImageProperties;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1;
import com.miri.backend.receipt.analysis.ReceiptImageAnalyzer;
import com.miri.backend.receipt.analysis.ReceiptPrompts;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.dto.ReceiptAnalysisAccepted;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 분석 접수(계약서 §4 {@code POST /receipt/analyses}, §5 "접수"). 모든 검사는 모집 잠금 아래에서 하고 {@code PENDING}을
 * 커밋한다. 분석기 호출은 Worker가 따로 한다.
 *
 * <p>검사 순서: 잠금·존재(404) → 담당자(403) → 조회 가능 상태(409) → 같은 요청 키의 재전송 판별 → 구매 진행 중(409) →
 * 영수증(404) → 현재 리비전(409) → 이미지 기한(410) → 진행 중 작업(409) → 분석기 사용 가능(503) → 호출 상한(429) →
 * 서비스 전체 대기량(503). 재전송은 상태·버전 검사보다 먼저 판별하므로 구매가 끝난 뒤에도 원래 결과를 돌려준다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisRequests {

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final ObjectProvider<ReceiptImageAnalyzer> analyzers;

	private final ReceiptAnalysisProperties properties;

	private final ReceiptImageProperties imageProperties;

	private final Clock clock;

	@Transactional
	public ReceiptAnalysisAccepted request(long memberId, long recruitmentId, long revision, UUID requestKey) {
		Recruitment recruitment = recruitments.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		ReceiptImageTransactions.requireHost(recruitment, memberId);
		Instant now = now();
		ReceiptImageTransactions.requireReadable(recruitment, now);
		Optional<Receipt> receipt = receipts.findByRecruitmentId(recruitmentId);
		Optional<ReceiptAnalysis> replay = receipt
				.flatMap(found -> analyses.findByReceiptIdAndRequestKey(found.getId(), requestKey));
		if (replay.isPresent()) {
			if (replay.get().getReceiptRevision() != revision) {
				throw new BusinessException(ErrorCode.RECEIPT_IDEMPOTENCY_CONFLICT);
			}
			return ReceiptAnalysisAccepted.of(replay.get());
		}

		recruitment.requirePurchasing(now);
		long receiptId = receipt.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND)).getId();
		ReceiptImage current = images.findByCurrentReceiptId(receiptId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		if (current.getId().revision() != revision) {
			throw new BusinessException(ErrorCode.RECEIPT_REVISION_CONFLICT);
		}
		if (!current.isAvailableAt(now)) {
			throw new BusinessException(ErrorCode.RECEIPT_IMAGE_EXPIRED);
		}
		if (analyses.findByActiveReceiptId(receiptId).isPresent()) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_IN_PROGRESS);
		}
		// 분석기가 설정되지 않은 배포에서는 접수하지 않는다. 쌓인 작업이 대기 만료로만 끝나는 것을 막는다.
		ReceiptImageAnalyzer analyzer = analyzers.getIfAvailable();
		if (analyzer == null) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_BUSY);
		}
		if (analyzer.external() && analyses.countChargedExternal(receiptId) >= imageProperties.maxExternalAttempts()) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_LIMIT_REACHED);
		}
		long waiting = analyses.countByStatusAndRequestedAtAfter(ReceiptAnalysis.Status.PENDING,
				now.minus(properties.pendingTimeout()));
		if (waiting >= properties.maxPending()) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_BUSY);
		}
		ReceiptAnalysis.AnalyzerMode mode = analyzer.external() ? ReceiptAnalysis.AnalyzerMode.EXTERNAL
				: ReceiptAnalysis.AnalyzerMode.FAKE;
		ReceiptAnalysis analysis = analyses.save(ReceiptAnalysis.pending(receiptId, revision, requestKey, mode,
				ReceiptExtractionV1.SCHEMA_VERSION,
				ReceiptPrompts.forCafe(properties.promptVersion(), recruitment.getCafe().getName()),
				properties.matcherVersion(), now));
		return ReceiptAnalysisAccepted.of(analysis);
	}

	/** 모집의 남은 외부 분석 호출 수. 같은 읽기 트랜잭션에서 호출한다. Fake 작업은 세지 않는다. */
	@Transactional(readOnly = true)
	public int remainingCalls(long receiptId) {
		long charged = analyses.countChargedExternal(receiptId);
		return (int) Math.max(0, imageProperties.maxExternalAttempts() - charged);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
