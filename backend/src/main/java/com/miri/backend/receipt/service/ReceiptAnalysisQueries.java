package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.ReceiptImageId;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;
import com.miri.backend.receipt.dto.ReceiptResponse;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 분석 시도와 결과 조회(Task 8-5a).
 *
 * <p><b>최신 유효 성공본</b>은 현재 이미지 리비전의 성공 시도 중 가장 최근 것이며, 상세 보관 기한 안에 있고 상세가 지워지지
 * 않았을 때만 있다. 같은 리비전을 다시 분석하다 실패하면 이전 성공본이 그대로 유효하고, 성공하면 새 시도가 대신한다. 이전
 * 리비전의 성공본은 교체 이후 유효하지 않다(계약서 §5 상태 관계).
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisQueries {

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final AnalysisDetailStore details;

	private final Clock clock;

	/**
	 * {@code GET /receipt}의 분석 정보. 호출하는 쪽이 담당자와 조회 가능 상태를 확인한 뒤 같은 읽기 트랜잭션에서 호출한다.
	 * 편집 가능 여부는 유효한 성공본이 있고, 구매 진행 중이며, 같은 리비전의 재분석이 진행 중이 아닐 때다.
	 */
	@Transactional(readOnly = true)
	public Summary summary(Recruitment recruitment, ReceiptImage current, Instant now) {
		long receiptId = current.getId().receiptId();
		long revision = current.getId().revision();
		ReceiptResponse.LatestAttempt latest = analyses
				.findFirstByReceiptIdAndReceiptRevisionOrderByIdDesc(receiptId, revision)
				.map(ReceiptAnalysisQueries::latestAttempt).orElse(null);
		Optional<ReceiptAnalysis> effective = effective(current, now);
		boolean reanalyzing = analyses.findByActiveReceiptId(receiptId)
				.filter(active -> active.getReceiptRevision() == revision).isPresent();
		boolean editable = effective.isPresent() && !reanalyzing
				&& recruitment.statusAt(now) == RecruitmentStatus.PURCHASING;
		return new Summary(latest, effective.map(ReceiptAnalysis::getId).orElse(null), editable);
	}

	/**
	 * 분석 상세. 다른 모집의 분석 번호는 404, 상세 보관 기한이 지났거나 상세가 지워졌으면 410이다. 유효한 성공본이 아니면 상태만
	 * 반환한다.
	 */
	@Transactional(readOnly = true)
	public ReceiptAnalysisResponse detail(long memberId, long recruitmentId, long analysisId) {
		Instant now = now();
		Recruitment recruitment = recruitments.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		ReceiptImageTransactions.requireHost(recruitment, memberId);
		ReceiptImageTransactions.requireReadable(recruitment, now);
		Receipt receipt = receipts.findByRecruitmentId(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		ReceiptAnalysis analysis = analyses.findById(analysisId)
				.filter(found -> found.getReceiptId() == receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		ReceiptImage image = images.findById(new ReceiptImageId(receipt.getId(), analysis.getReceiptRevision()))
				.orElseThrow(() -> new IllegalStateException("Analysis refers to a missing receipt revision"));
		if (!now.isBefore(image.getDetailExpiresAt()) || analysis.getDetailPurgedAt() != null) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_EXPIRED);
		}
		boolean effective = images.findByCurrentReceiptId(receipt.getId())
				.flatMap(current -> effective(current, now))
				.filter(found -> found.getId() == analysisId)
				.isPresent();
		ReceiptAnalysisResponse.Result result = effective ? new ReceiptAnalysisResponse.Result(analysis.getCoverage(),
				analysis.getComparisonVersion(), analysis.getEditVersion(),
				details.read(analysisId, SnapshotSlot.INITIAL), details.read(analysisId, SnapshotSlot.CURRENT)) : null;
		return new ReceiptAnalysisResponse(analysis.getId(), analysis.getReceiptRevision(), analysis.getStatus(),
				effective, analysis.getFailureCode(), analysis.getInvalidationCode(), analysis.getRequestedAt(),
				analysis.getStartedAt(), analysis.getFinishedAt(), result);
	}

	/** 현재 이미지의 최신 유효 성공본. 상세 보관 기한이 지났거나 상세가 지워졌으면 없다. */
	public Optional<ReceiptAnalysis> effective(ReceiptImage current, Instant now) {
		if (!now.isBefore(current.getDetailExpiresAt())) {
			return Optional.empty();
		}
		return analyses.findFirstByReceiptIdAndReceiptRevisionAndStatusOrderByIdDesc(current.getId().receiptId(),
				current.getId().revision(), ReceiptAnalysis.Status.SUCCEEDED).filter(ReceiptAnalysis::hasDetail);
	}

	private static ReceiptResponse.LatestAttempt latestAttempt(ReceiptAnalysis analysis) {
		return new ReceiptResponse.LatestAttempt(analysis.getId(), analysis.getStatus().name(),
				analysis.getFailureCode() == null ? null : analysis.getFailureCode().name(),
				analysis.getInvalidationCode() == null ? null : analysis.getInvalidationCode().name());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	/** {@code GET /receipt}의 분석 필드. */
	public record Summary(ReceiptResponse.LatestAttempt latestAttempt, Long effectiveAnalysisId, boolean editable) {

		public static final Summary NONE = new Summary(null, null, false);

	}

}
