package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.receipt.ReceiptAnalysisProperties;
import com.miri.backend.receipt.analysis.ReceiptPrompts;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptAnalysis.InvalidationCode;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.ReceiptImageId;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository.JobTarget;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * Worker의 DB 단계(계약서 §5 "선점"과 만료). 후보 조회는 잠그지 않는 별도 읽기 트랜잭션이고, 상태를 바꾸는 트랜잭션은 모집 잠금을
 * 첫 조회로 얻은 뒤 후보의 상태를 다시 확인한다. 후보 조회에서 읽은 상태는 재사용하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisJobs {

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final ReceiptAnalysisProperties properties;

	private final Clock clock;

	/** 선점한 작업. 파일 읽기와 분석기 호출은 이 값으로 트랜잭션 밖에서 한다. */
	public record Claim(long recruitmentId, long analysisId, UUID token, StorageKey key, String contentType,
			int schemaVersion, String promptVersion, boolean external) {
	}

	@Transactional(readOnly = true)
	public List<JobTarget> claimable(int limit) {
		return analyses.findClaimable(now().minus(properties.pendingTimeout()), PageRequest.of(0, limit));
	}

	@Transactional(readOnly = true)
	public List<JobTarget> pendingExpired(int limit) {
		return analyses.findPendingExpired(now().minus(properties.pendingTimeout()), PageRequest.of(0, limit));
	}

	@Transactional(readOnly = true)
	public List<JobTarget> leaseExpired(int limit) {
		return analyses.findLeaseExpired(now(), PageRequest.of(0, limit));
	}

	@Transactional(readOnly = true)
	public List<JobTarget> dispatchExpired(int limit) {
		return analyses.findFinishedDispatchExpired(now(), PageRequest.of(0, limit));
	}

	@Transactional(readOnly = true)
	public List<JobTarget> imageExpired(int limit) {
		return analyses.findActiveWithExpiredImage(now(), PageRequest.of(0, limit));
	}

	/**
	 * 대기 작업을 선점한다. 전용 실행 스레드가 작업을 실제로 시작할 때 호출한다. 여러 실행이 경쟁해도 모집 잠금 아래 한 실행만
	 * {@code PENDING}을 본다. 대기 기한이 지났거나 접수 이후 설정이 바뀐 작업은 {@code WORKER_LOST}로, 구매가 끝났거나 이미지가
	 * 교체·만료된 작업은 무효화로 끝낸다.
	 *
	 * @param external 현재 분석기가 외부 공급자인지
	 */
	@Transactional
	public Optional<Claim> claim(long recruitmentId, long analysisId, boolean external) {
		Recruitment recruitment = lock(recruitmentId);
		if (recruitment == null) {
			return Optional.empty();
		}
		Instant now = now();
		ReceiptAnalysis analysis = owned(recruitmentId, analysisId);
		if (analysis == null || analysis.getStatus() != ReceiptAnalysis.Status.PENDING) {
			return Optional.empty();
		}
		if (analysis.isPendingExpired(now, properties.pendingTimeout())) {
			analysis.loseWorker(now);
			return Optional.empty();
		}
		InvalidationCode invalid = invalidation(recruitment, analysis, now);
		if (invalid != null) {
			analysis.invalidate(invalid, now);
			return Optional.empty();
		}
		boolean sameSettings = (analysis.getAnalyzerMode() == ReceiptAnalysis.AnalyzerMode.EXTERNAL) == external
				&& ReceiptPrompts.accepts(properties.promptVersion(), analysis.getPromptVersion())
				&& analysis.getMatcherVersion().equals(properties.matcherVersion());
		if (!sameSettings) {
			// 접수와 실행 사이에 배포 설정이 바뀌었다. 다른 지시문·매칭 규칙·공급자로 실행하지 않고 다시 요청하게 한다.
			analysis.loseWorker(now);
			return Optional.empty();
		}
		UUID token = UUID.randomUUID();
		analysis.claim(token, now, now.plus(properties.lease()));
		ReceiptImage image = images.findByCurrentReceiptId(analysis.getReceiptId()).orElseThrow();
		return Optional.of(new Claim(recruitmentId, analysisId, token, new StorageKey(image.getStorageKey()),
				image.getContentType(), analysis.getSchemaVersion(), analysis.getPromptVersion(), external));
	}

	/** 대기 기한이 지난 대기 작업을 {@code WORKER_LOST}로 끝낸다. */
	@Transactional
	public void expirePending(long recruitmentId, long analysisId) {
		if (lock(recruitmentId) == null) {
			return;
		}
		Instant now = now();
		ReceiptAnalysis analysis = owned(recruitmentId, analysisId);
		if (analysis != null && analysis.isPendingExpired(now, properties.pendingTimeout())) {
			analysis.loseWorker(now);
		}
	}

	/** 실행 기한이 지난 작업을 {@code WORKER_LOST}로 끝낸다. 재기동 전에 끊긴 실행도 같으며 다시 보내지 않는다. */
	@Transactional
	public void expireLease(long recruitmentId, long analysisId) {
		if (lock(recruitmentId) == null) {
			return;
		}
		Instant now = now();
		ReceiptAnalysis analysis = owned(recruitmentId, analysisId);
		if (analysis != null && analysis.isLeaseExpired(now)) {
			analysis.loseWorker(now);
		}
	}

	/**
	 * 끝난 시도(주로 실행 중 무효화된 외부 시도)의 전송 예약 기한이 지났으면 전송 불명으로 바꾼다. 무효화 상태와 호출 차감은
	 * 그대로다.
	 */
	@Transactional
	public void expireDispatch(long recruitmentId, long analysisId) {
		if (lock(recruitmentId) == null) {
			return;
		}
		ReceiptAnalysis analysis = owned(recruitmentId, analysisId);
		if (analysis != null) {
			analysis.expireDispatch(now());
		}
	}

	/** 구매 종료·교체·이미지 만료로 더는 반영할 수 없는 진행 중 작업을 무효화한다. */
	@Transactional
	public void invalidateIfStale(long recruitmentId, long analysisId) {
		Recruitment recruitment = lock(recruitmentId);
		if (recruitment == null) {
			return;
		}
		Instant now = now();
		ReceiptAnalysis analysis = owned(recruitmentId, analysisId);
		if (analysis == null || !analysis.isActive()) {
			return;
		}
		InvalidationCode invalid = invalidation(recruitment, analysis, now);
		if (invalid != null) {
			analysis.invalidate(invalid, now);
		}
	}

	/** 반영할 수 없는 이유. 구매 종료, 교체, 이미지 만료 순으로 본다. */
	private InvalidationCode invalidation(Recruitment recruitment, ReceiptAnalysis analysis, Instant now) {
		if (recruitment.statusAt(now) != RecruitmentStatus.PURCHASING) {
			return InvalidationCode.PURCHASE_ENDED;
		}
		ReceiptImage image = images.findById(new ReceiptImageId(analysis.getReceiptId(), analysis.getReceiptRevision()))
				.orElseThrow();
		if (!image.isCurrent()) {
			return InvalidationCode.REPLACED;
		}
		return image.isAvailableAt(now) ? null : InvalidationCode.IMAGE_EXPIRED;
	}

	private ReceiptAnalysis owned(long recruitmentId, long analysisId) {
		ReceiptAnalysis analysis = analyses.findById(analysisId).orElse(null);
		if (analysis == null) {
			return null;
		}
		boolean sameRecruitment = receipts.findById(analysis.getReceiptId()).map(Receipt::getRecruitmentId)
				.filter(owner -> owner == recruitmentId).isPresent();
		return sameRecruitment ? analysis : null;
	}

	private Recruitment lock(long recruitmentId) {
		return recruitments.findByIdForUpdate(recruitmentId).orElse(null);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
