package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.comparison.ReceiptComparator;
import com.miri.backend.receipt.comparison.ReceiptComparison;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/**
 * 분석 결과 반영의 DB 단계(계약서 §5 "결과 반영"). 모든 쓰기는 기존 모집 행 잠금에서 시작한다.
 *
 * <p>잠금이 트랜잭션의 첫 조회여야 잠금 이후의 최신 커밋을 읽는다(InnoDB 일관된 읽기는 첫 조회 시점에 고정된다). 그래서 분석
 * 번호로 모집을 찾는 조회는 {@link #recruitmentIdOf}의 별도 트랜잭션에서 먼저 한다. 분석의 영수증과 영수증의 모집은 바뀌지 않으므로
 * 미리 찾은 값을 잠금 뒤에 다시 대조하면 충분하다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisTransactions {

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final AnalysisDetailStore details;

	private final ComparisonInputAssembler assembler;

	private final EntityManager entityManager;

	private final Clock clock;

	/**
	 * 결과 반영의 처리 결과. 반영하지 않은 경우에는 결과와 상태를 바꾸지 않는다. 같은 선점 토큰의 외부 전송 증거만 회계 상태에
	 * 기록한다.
	 */
	public enum Recording {

		/** 추출·비교 결과와 성공 상태를 함께 저장했다. */
		SUCCEEDED,

		/** 실패 상태와 실패 코드를 저장했다. */
		FAILED,

		/** 실행 중이 아니거나 선점 토큰이 다르거나 실행 만료가 지났다. 다른 실행이 소유하거나 이미 끝난 시도다. */
		NOT_OWNER,

		/**
		 * 구매가 끝났거나, 이미지가 교체·만료됐거나, 같은 리비전에 더 최근 시도가 있다. 무효화 상태는 교체·확정·취소 트랜잭션과
		 * Worker의 이미지 만료 처리가 기록한다.
		 */
		STALE

	}

	@Transactional(readOnly = true)
	public long recruitmentIdOf(long analysisId) {
		return entityManager.createQuery("""
				select r.recruitmentId from ReceiptAnalysis a, Receipt r
				where a.id = :analysisId and r.id = a.receiptId
				""", Long.class).setParameter("analysisId", analysisId).getResultStream().findFirst()
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
	}

	/**
	 * 검증을 통과한 추출 결과로 비교를 재현하고 {@code INITIAL}·{@code CURRENT} 두 벌과 성공 상태를 한 트랜잭션에 저장한다.
	 * 비교 대상은 잠금 이후에 읽은 마감 주문과 카탈로그다. 중간에 실패하면 상세 행과 상태가 모두 롤백된다.
	 */
	@Transactional
	public Recording applySuccess(long recruitmentId, long analysisId, UUID claimToken, DeliveryEvidence evidence,
			ExtractionValidationResult.Valid valid) {
		Recruitment recruitment = lockRecruitment(recruitmentId);
		Instant now = now();
		ReceiptAnalysis analysis = ownedAnalysis(recruitmentId, analysisId);
		analysis.recordDelivery(claimToken, evidence);
		if (!analysis.isRunningWith(claimToken, now)) {
			return Recording.NOT_OWNER;
		}
		if (!isApplicable(recruitment, analysis, now)) {
			return Recording.STALE;
		}
		ReceiptComparison comparison = ReceiptComparator.compare(valid, assembler.assemble(recruitment, analysis));
		details.insert(analysisId, SnapshotSlot.INITIAL, comparison);
		details.insert(analysisId, SnapshotSlot.CURRENT, comparison);
		analysis.succeed(comparison.coverage(), now);
		return Recording.SUCCEEDED;
	}

	/**
	 * 성공과 같은 적용 조건을 통과한 시도의 실패를 기록한다. 이전 성공본과 검토는 그대로 유효하다.
	 */
	@Transactional
	public Recording applyFailure(long recruitmentId, long analysisId, UUID claimToken, DeliveryEvidence evidence,
			AnalysisFailureCode code) {
		Recruitment recruitment = lockRecruitment(recruitmentId);
		Instant now = now();
		ReceiptAnalysis analysis = ownedAnalysis(recruitmentId, analysisId);
		analysis.recordDelivery(claimToken, evidence);
		if (!analysis.isRunningWith(claimToken, now)) {
			return Recording.NOT_OWNER;
		}
		if (!isApplicable(recruitment, analysis, now)) {
			return Recording.STALE;
		}
		analysis.fail(code, now);
		return Recording.FAILED;
	}

	/**
	 * 외부 분석기의 전송 직전 예약(계약서 §5 "읽기·전송 예약"). 결과 반영과 같은 소유권·적용 조건을 짧은 트랜잭션에서 확인하고
	 * {@code DISPATCHING}을 커밋한다. 조건을 어기면 보내지 않는다.
	 *
	 * @return 전송해도 되는지
	 */
	@Transactional
	public boolean reserveDispatch(long recruitmentId, long analysisId, UUID claimToken) {
		Recruitment recruitment = lockRecruitment(recruitmentId);
		Instant now = now();
		ReceiptAnalysis analysis = ownedAnalysis(recruitmentId, analysisId);
		if (!analysis.isRunningWith(claimToken, now) || !isApplicable(recruitment, analysis, now)) {
			return false;
		}
		analysis.reserveDispatch(now);
		return true;
	}

	/** 현재 리비전, 이미지 기한, 같은 리비전의 최신 시도, 구매 진행 중을 모두 확인한다. */
	private boolean isApplicable(Recruitment recruitment, ReceiptAnalysis analysis, Instant now) {
		if (recruitment.statusAt(now) != RecruitmentStatus.PURCHASING) {
			return false;
		}
		boolean currentImage = images.findByCurrentReceiptId(analysis.getReceiptId())
				.filter(image -> image.getId().revision() == analysis.getReceiptRevision())
				.filter(image -> image.isAvailableAt(now))
				.isPresent();
		boolean latest = analyses
				.findFirstByReceiptIdAndReceiptRevisionOrderByIdDesc(analysis.getReceiptId(), analysis.getReceiptRevision())
				.filter(found -> found.getId().equals(analysis.getId()))
				.isPresent();
		return currentImage && latest;
	}

	private ReceiptAnalysis ownedAnalysis(long recruitmentId, long analysisId) {
		ReceiptAnalysis analysis = analyses.findById(analysisId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		boolean sameRecruitment = receipts.findById(analysis.getReceiptId()).map(Receipt::getRecruitmentId)
				.filter(owner -> owner == recruitmentId).isPresent();
		if (!sameRecruitment) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND);
		}
		return analysis;
	}

	private Recruitment lockRecruitment(long recruitmentId) {
		return recruitments.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
