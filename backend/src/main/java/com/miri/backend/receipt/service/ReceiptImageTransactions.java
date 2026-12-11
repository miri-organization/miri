package com.miri.backend.receipt.service;

import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.receipt.ReceiptImageProperties;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.ReceiptImageId;
import com.miri.backend.receipt.dto.ReceiptResponse;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptImageRepository.CleanupTarget;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/** DB 단계만 처리한다. 쓰기와 보상 확인은 기존 모집 행 잠금에서 시작한다. */
@Service
@RequiredArgsConstructor
public class ReceiptImageTransactions {

	/** 담당자가 영수증과 분석 자료를 조회할 수 있는 모집 상태(계약서 §4). */
	static final Set<RecruitmentStatus> VISIBLE_STATES = EnumSet.of(RecruitmentStatus.PURCHASING,
			RecruitmentStatus.PURCHASE_CONFIRMED, RecruitmentStatus.COMPLETED, RecruitmentStatus.CANCELLED);

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final EntityManager entityManager;

	private final ReceiptImageProperties properties;

	private final ReceiptAnalysisQueries analysisQueries;

	private final ReceiptAnalysisRequests analysisRequests;

	private final ReceiptAnalysisInvalidator analysisInvalidator;

	private final Clock clock;

	@Transactional(readOnly = true)
	public void checkHost(long memberId, long recruitmentId) {
		hostedRecruitment(memberId, recruitmentId);
	}

	/** 담당자 확인과 요청 지문 계산 이후, 파일 I/O 전에 이미 커밋된 요청을 확인한다. */
	@Transactional(readOnly = true)
	public Optional<ReceiptResponse.Registered> findReplay(long recruitmentId, UUID requestKey, byte[] requestHash) {
		Instant now = now();
		return receipts.findByRecruitmentId(recruitmentId)
				.flatMap(receipt -> images.findByIdReceiptIdAndUploadRequestKey(receipt.getId(), requestKey))
				.filter(image -> now.isBefore(image.getDetailExpiresAt()))
				.map(image -> replay(image, requestHash));
	}

	@Transactional(readOnly = true)
	public ReceiptResponse getReceipt(long memberId, long recruitmentId) {
		Instant now = now();
		Recruitment recruitment = hostedRecruitment(memberId, recruitmentId);
		requireReadable(recruitment, now);
		return receipts.findByRecruitmentId(recruitmentId)
				.map(receipt -> {
					Optional<ReceiptImage> current = images.findByCurrentReceiptId(receipt.getId());
					ReceiptResponse.Image image = current.map(found -> metadata(found, now)).orElse(null);
					// 분석 시도와 결과는 현재 이미지 기준으로만 조회한다. 호출 횟수는 모집의 모든 리비전을 센다.
					var analysis = current.map(found -> analysisQueries.summary(recruitment, found, now))
							.orElse(ReceiptAnalysisQueries.Summary.NONE);
					return new ReceiptResponse(receipt.getId(), receipt.getLastRevision(), image,
							analysis.latestAttempt(), analysis.effectiveAnalysisId(), analysis.editable(),
							analysisRequests.remainingCalls(receipt.getId()));
				})
				.orElseGet(() -> new ReceiptResponse(null, 0, null, null, null, false,
						properties.maxExternalAttempts()));
	}

	@Transactional(readOnly = true)
	public FileRead fileFor(long memberId, long recruitmentId, long revision) {
		Instant now = now();
		requireReadable(hostedRecruitment(memberId, recruitmentId), now);
		Receipt receipt = receipts.findByRecruitmentId(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		ReceiptImage image = images.findByCurrentReceiptId(receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		if (image.getId().revision() != revision) {
			throw new BusinessException(ErrorCode.RECEIPT_REVISION_CONFLICT);
		}
		if (!image.isAvailableAt(now)) {
			throw new BusinessException(ErrorCode.RECEIPT_IMAGE_EXPIRED);
		}
		return new FileRead(new StorageKey(image.getStorageKey()), image.getContentType(), image.getByteSize());
	}

	@Transactional
	public Registration register(long memberId, long recruitmentId, long expectedRevision, UUID requestKey,
			byte[] requestHash, StorageKey newKey, String contentType, int size, int width, int height) {
		Recruitment recruitment = lockRecruitment(recruitmentId);
		requireHost(recruitment, memberId);
		Instant now = now();
		Receipt receipt = receipts.findByRecruitmentId(recruitmentId).orElse(null);

		if (receipt != null) {
			ReceiptImage previousRequest = images.findByIdReceiptIdAndUploadRequestKey(receipt.getId(), requestKey)
					.orElse(null);
			if (previousRequest != null && now.isBefore(previousRequest.getDetailExpiresAt())) {
				return new Registration(replay(previousRequest, requestHash), false);
			}
			if (previousRequest != null) {
				previousRequest.purgeUploadRequest();
			}
		}

		recruitment.requirePurchasing(now);
		long lastRevision = receipt == null ? 0 : receipt.getLastRevision();
		if (lastRevision != expectedRevision || lastRevision == Receipt.MAX_REVISION) {
			throw new BusinessException(ErrorCode.RECEIPT_REVISION_CONFLICT);
		}
		if (receipt == null) {
			receipt = receipts.save(new Receipt(recruitmentId, now));
		} else {
			images.findByCurrentReceiptId(receipt.getId())
					.ifPresent(previous -> previous.retire(now.plus(properties.replacementGrace())));
			// 교체 전 리비전의 진행 중 분석은 같은 트랜잭션에서 무효화한다(계약서 §1 교체 순서).
			analysisInvalidator.invalidateActive(receipt.getId(), ReceiptAnalysis.InvalidationCode.REPLACED, now);
			// InnoDB의 유일 제약은 다음 INSERT 전에 현재 행의 UPDATE가 도달해야 한다.
			images.flush();
		}

		ReceiptImage image = new ReceiptImage(new ReceiptImageId(receipt.getId(), lastRevision + 1), newKey.value(),
				contentType, size, width, height, requestKey, requestHash, now, now.plus(properties.imageRetention()),
				now.plus(properties.detailRetention()));
		entityManager.persist(image);
		entityManager.flush();
		receipt.issueRevision(now);
		return new Registration(registered(image), true);
	}

	@Transactional
	public boolean canDeleteAfterRegistrationFailure(long recruitmentId, StorageKey key) {
		// 늦게 끝난 COMMIT과 경합하더라도 같은 모집 잠금을 다시 얻은 뒤 참조를 본다.
		lockRecruitment(recruitmentId);
		return !images.existsByStorageKey(key.value());
	}

	@Transactional(readOnly = true)
	public boolean isReferenced(StorageKey key) {
		return images.existsByStorageKey(key.value());
	}

	@Transactional(readOnly = true)
	public List<CleanupTarget> filesDue(Instant now) {
		return images.findFilesDue(now, PageRequest.of(0, properties.cleanupBatchSize()));
	}

	@Transactional(readOnly = true)
	public List<CleanupTarget> uploadRequestsDue(Instant now) {
		return images.findUploadRequestsDue(now, PageRequest.of(0, properties.cleanupBatchSize()));
	}

	@Transactional
	public StorageKey keyToDelete(CleanupTarget target, Instant now) {
		lockRecruitment(target.getRecruitmentId());
		return images.findById(target.getImageId()).filter(image -> image.getNextDeleteAt() != null
				&& !image.getNextDeleteAt().isAfter(now) && image.getStorageKey() != null)
				.map(image -> new StorageKey(image.getStorageKey())).orElse(null);
	}

	@Transactional
	public void finishDeletion(CleanupTarget target, StorageKey key, boolean deleted, Instant now) {
		lockRecruitment(target.getRecruitmentId());
		images.findById(target.getImageId()).filter(image -> key.value().equals(image.getStorageKey()))
				.ifPresent(image -> {
					if (deleted) {
						image.markDeleted(now);
					} else {
						image.rescheduleDeletion(now.plus(properties.deleteRetryDelay()));
					}
				});
	}

	@Transactional
	public void purgeUploadRequest(CleanupTarget target, Instant now) {
		lockRecruitment(target.getRecruitmentId());
		images.findById(target.getImageId()).filter(image -> !image.getDetailExpiresAt().isAfter(now))
				.ifPresent(ReceiptImage::purgeUploadRequest);
	}

	private Recruitment lockRecruitment(long recruitmentId) {
		return recruitments.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
	}

	private Recruitment hostedRecruitment(long memberId, long recruitmentId) {
		Recruitment recruitment = recruitments.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		requireHost(recruitment, memberId);
		return recruitment;
	}

	static void requireHost(Recruitment recruitment, long memberId) {
		if (!recruitment.isHostedBy(memberId)) {
			throw new BusinessException(ErrorCode.ACCESS_DENIED);
		}
	}

	static void requireReadable(Recruitment recruitment, Instant now) {
		if (!VISIBLE_STATES.contains(recruitment.statusAt(now))) {
			throw new BusinessException(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		}
	}

	private static ReceiptResponse.Image metadata(ReceiptImage image, Instant now) {
		var availability = image.isAvailableAt(now)
				? ReceiptResponse.Availability.AVAILABLE : ReceiptResponse.Availability.EXPIRED;
		return new ReceiptResponse.Image(image.getId().revision(), availability, image.getContentType(),
				image.getByteSize(), image.getWidth(), image.getHeight(), image.getUploadedAt(),
				image.getFileExpiresAt());
	}

	private static ReceiptResponse.Registered registered(ReceiptImage image) {
		return new ReceiptResponse.Registered(image.getId().receiptId(), image.getId().revision(),
				image.getUploadedAt());
	}

	private static ReceiptResponse.Registered replay(ReceiptImage image, byte[] requestHash) {
		if (!MessageDigest.isEqual(image.getUploadRequestHash(), requestHash)) {
			throw new BusinessException(ErrorCode.RECEIPT_IDEMPOTENCY_CONFLICT);
		}
		return registered(image);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	public record FileRead(StorageKey key, String contentType, int byteSize) {
	}

	public record Registration(ReceiptResponse.Registered response, boolean usesNewFile) {
	}

}
