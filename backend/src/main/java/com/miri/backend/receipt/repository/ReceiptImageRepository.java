package com.miri.backend.receipt.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.ReceiptImageId;

public interface ReceiptImageRepository extends JpaRepository<ReceiptImage, ReceiptImageId> {

	Optional<ReceiptImage> findByCurrentReceiptId(long receiptId);

	Optional<ReceiptImage> findByIdReceiptIdAndUploadRequestKey(long receiptId, UUID requestKey);

	boolean existsByStorageKey(UUID storageKey);

	@Query("""
			select r.recruitmentId as recruitmentId, i.id as imageId from ReceiptImage i, Receipt r
			where r.id = i.id.receiptId and i.nextDeleteAt <= :now
			order by i.nextDeleteAt, i.id.receiptId, i.id.revision
			""")
	List<CleanupTarget> findFilesDue(Instant now, Pageable page);

	@Query("""
			select r.recruitmentId as recruitmentId, i.id as imageId from ReceiptImage i, Receipt r
			where r.id = i.id.receiptId and i.detailExpiresAt <= :now and i.uploadRequestKey is not null
			order by i.detailExpiresAt, i.id.receiptId, i.id.revision
			""")
	List<CleanupTarget> findUploadRequestsDue(Instant now, Pageable page);

	interface CleanupTarget {
		long getRecruitmentId();

		ReceiptImageId getImageId();
	}

}
