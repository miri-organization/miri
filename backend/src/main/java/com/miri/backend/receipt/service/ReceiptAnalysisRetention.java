package com.miri.backend.receipt.service;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.receipt.ReceiptImageProperties;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.ReceiptImageId;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository.DetailTarget;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 분석 상세 보관 만료 정리(NFR-17, 계약서 §7). 이미지 행의 {@code detail_expires_at}이 지난 성공 시도의 {@code INITIAL}·
 * {@code CURRENT} 줄과 비교 행을 지우고 {@code detail_purged_at}을 기록한다.
 *
 * <p>상세 조회·수정·확정은 같은 기한부터 이미 막혀 있으므로(410) 정리는 물리 삭제만 한다. 시도마다 모집 잠금 트랜잭션 하나에서
 * 줄 → 비교 → 시도 표시 순으로 처리해 일부만 지워진 상태를 남기지 않는다. 잠금 뒤 기한·상태·삭제 여부를 다시 확인하므로 같은
 * 후보를 여러 번 처리해도 한 번만 지운다. 시도 행의 상태·전송 상태·활용 시각과 모집의 확정 요약은 남긴다. 이미지 파일과 업로드
 * 요청 키 정리는 {@link ReceiptImageCleanup}이 같은 기한으로 따로 한다. 주기 실행은 {@link ReceiptAnalysisDetailCleanup}이다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisRetention {

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final AnalysisDetailStore details;

	private final ReceiptImageProperties properties;

	/** 정리 후보를 읽는 위치. {@link #START}는 처음부터다. */
	public record Cursor(Instant detailExpiresAt, long analysisId) {

		public static final Cursor START = new Cursor(Instant.EPOCH, 0);

		static Cursor after(DetailTarget target) {
			return new Cursor(target.getDetailExpiresAt(), target.getAnalysisId());
		}

	}

	/** 한 주기에 지울 최대 시도 수. 기존 파일 정리의 묶음 크기를 쓴다. */
	public int batchSize() {
		return properties.cleanupBatchSize();
	}

	/** 커서 다음의 정리 후보 한 쪽. 잠그지 않는 읽기이며 처리 트랜잭션이 다시 확인한다. */
	@Transactional(readOnly = true)
	public List<DetailTarget> due(Instant now, Cursor after) {
		return analyses.findDetailExpired(now, after.detailExpiresAt(), after.analysisId(),
				PageRequest.of(0, properties.cleanupBatchSize()));
	}

	/**
	 * 시도 하나의 상세를 지운다.
	 *
	 * @return 이번 호출에서 지웠는지. 이미 지웠거나 기한 전이면 false
	 */
	@Transactional
	public boolean purge(long recruitmentId, long analysisId, Instant now) {
		if (recruitments.findByIdForUpdate(recruitmentId).isEmpty()) {
			return false;
		}
		ReceiptAnalysis analysis = analyses.findById(analysisId).orElse(null);
		if (analysis == null || !analysis.hasDetail() || !owned(analysis, recruitmentId)) {
			return false;
		}
		ReceiptImage image = images.findById(new ReceiptImageId(analysis.getReceiptId(), analysis.getReceiptRevision()))
				.orElseThrow();
		if (image.getDetailExpiresAt().isAfter(now)) {
			return false;
		}
		details.deleteDetail(analysisId);
		analysis.purgeDetail(now);
		return true;
	}

	private boolean owned(ReceiptAnalysis analysis, long recruitmentId) {
		return receipts.findById(analysis.getReceiptId()).map(Receipt::getRecruitmentId)
				.filter(owner -> owner == recruitmentId).isPresent();
	}

}
