package com.miri.backend.receipt.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.receipt.domain.Receipt;

public interface ReceiptRepository extends JpaRepository<Receipt, Long> {

	Optional<Receipt> findByRecruitmentId(long recruitmentId);

}
