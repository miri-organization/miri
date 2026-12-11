package com.miri.backend.receipt.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptAnalysis.Status;

public interface ReceiptAnalysisRepository extends JpaRepository<ReceiptAnalysis, Long> {

	/** 리비전의 최신 시도. 모집 잠금 아래 접수하므로 ID 순서가 접수 순서다(계약서 §1). */
	Optional<ReceiptAnalysis> findFirstByReceiptIdAndReceiptRevisionOrderByIdDesc(long receiptId, long revision);

	/** 리비전의 최신 성공 시도. 상세가 지워졌는지는 호출하는 쪽이 {@link ReceiptAnalysis#hasDetail()}로 확인한다. */
	Optional<ReceiptAnalysis> findFirstByReceiptIdAndReceiptRevisionAndStatusOrderByIdDesc(long receiptId,
			long revision, Status status);

	/** 영수증의 진행 중(PENDING·RUNNING) 시도. 생성 컬럼의 유일 제약으로 최대 한 건이다. */
	Optional<ReceiptAnalysis> findByActiveReceiptId(long receiptId);

	/** 같은 영수증의 접수 요청 키. {@code (receipt_id, request_key)}가 유일하다. */
	Optional<ReceiptAnalysis> findByReceiptIdAndRequestKey(long receiptId, UUID requestKey);

	/** 서비스 전체에서 대기 기한 안의 대기 작업 수(계약서 §5의 접수 가드). 잠그지 않는 조회다. */
	long countByStatusAndRequestedAtAfter(Status status, Instant cutoff);

	/**
	 * 모집의 외부 분석 호출 예약·차감 수(계약서 §5 상한). 전송 예약·전송·전송 불명은 차감, 진행 중인 미전송 외부 작업은 예약으로
	 * 한 번씩 센다. Fake는 세지 않는다. 같은 모집의 접수 잠금 아래 호출해야 상한이 지켜진다.
	 */
	@Query("""
			select count(a) from ReceiptAnalysis a
			where a.receiptId = :receiptId
			and a.analyzerMode = com.miri.backend.receipt.domain.ReceiptAnalysis.AnalyzerMode.EXTERNAL
			and (a.dispatchState <> com.miri.backend.receipt.domain.ReceiptAnalysis.DispatchState.NOT_SENT
				or a.status in (com.miri.backend.receipt.domain.ReceiptAnalysis.Status.PENDING,
					com.miri.backend.receipt.domain.ReceiptAnalysis.Status.RUNNING))
			""")
	long countChargedExternal(long receiptId);

	/** 선점할 대기 작업 후보(접수 순). 잠그지 않는 조회이며 선점 트랜잭션이 모집 잠금 뒤 다시 확인한다. */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId from ReceiptAnalysis a, Receipt r
			where r.id = a.receiptId and a.status = com.miri.backend.receipt.domain.ReceiptAnalysis.Status.PENDING
			and a.requestedAt > :cutoff
			order by a.requestedAt, a.id
			""")
	List<JobTarget> findClaimable(Instant cutoff, Pageable page);

	/** 대기 기한이 지난 대기 작업 후보. */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId from ReceiptAnalysis a, Receipt r
			where r.id = a.receiptId and a.status = com.miri.backend.receipt.domain.ReceiptAnalysis.Status.PENDING
			and a.requestedAt <= :cutoff
			order by a.requestedAt, a.id
			""")
	List<JobTarget> findPendingExpired(Instant cutoff, Pageable page);

	/** 실행 기한이 지난 실행 작업 후보. */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId from ReceiptAnalysis a, Receipt r
			where r.id = a.receiptId and a.status = com.miri.backend.receipt.domain.ReceiptAnalysis.Status.RUNNING
			and a.leaseUntil <= :now
			order by a.leaseUntil, a.id
			""")
	List<JobTarget> findLeaseExpired(Instant now, Pageable page);

	/** 분석 대상 이미지의 파일 기한이 지난 진행 중 작업 후보. */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId from ReceiptAnalysis a, Receipt r, ReceiptImage i
			where r.id = a.receiptId and i.id.receiptId = a.receiptId and i.id.revision = a.receiptRevision
			and a.status in (com.miri.backend.receipt.domain.ReceiptAnalysis.Status.PENDING,
				com.miri.backend.receipt.domain.ReceiptAnalysis.Status.RUNNING)
			and i.fileExpiresAt <= :now
			order by a.id
			""")
	List<JobTarget> findActiveWithExpiredImage(Instant now, Pageable page);

	/**
	 * 끝난 시도 중 전송 예약({@code DISPATCHING})의 실행 기한이 지난 후보. 실행 중 무효화된 외부 시도가 여기에 남는다.
	 * {@code (dispatch_state, lease_until, id)} 인덱스를 쓴다.
	 */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId from ReceiptAnalysis a, Receipt r
			where r.id = a.receiptId
			and a.dispatchState = com.miri.backend.receipt.domain.ReceiptAnalysis.DispatchState.DISPATCHING
			and a.status not in (com.miri.backend.receipt.domain.ReceiptAnalysis.Status.PENDING,
				com.miri.backend.receipt.domain.ReceiptAnalysis.Status.RUNNING)
			and a.leaseUntil <= :now
			order by a.leaseUntil, a.id
			""")
	List<JobTarget> findFinishedDispatchExpired(Instant now, Pageable page);

	/**
	 * 상세 보관 기한({@code receipt_image.detail_expires_at})이 지났고 상세가 남은 성공 시도 후보를 {@code (기한, ID)} 순서의
	 * 커서 다음부터 읽는다. 정리 주기는 커서를 넘기며 읽으므로 실패한 대상이 앞쪽에 남아도 뒤의 대상을 가리지 않는다.
	 */
	@Query("""
			select r.recruitmentId as recruitmentId, a.id as analysisId, i.detailExpiresAt as detailExpiresAt
			from ReceiptAnalysis a, Receipt r, ReceiptImage i
			where r.id = a.receiptId and i.id.receiptId = a.receiptId and i.id.revision = a.receiptRevision
			and a.status = com.miri.backend.receipt.domain.ReceiptAnalysis.Status.SUCCEEDED
			and a.detailPurgedAt is null and i.detailExpiresAt <= :now
			and (i.detailExpiresAt > :afterExpiresAt or (i.detailExpiresAt = :afterExpiresAt and a.id > :afterId))
			order by i.detailExpiresAt, a.id
			""")
	List<DetailTarget> findDetailExpired(Instant now, Instant afterExpiresAt, long afterId, Pageable page);

	interface DetailTarget {

		long getRecruitmentId();

		long getAnalysisId();

		Instant getDetailExpiresAt();

	}

	interface JobTarget {

		long getRecruitmentId();

		long getAnalysisId();

	}

}
