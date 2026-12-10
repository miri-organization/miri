package com.miri.backend.report.repository;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.report.domain.TradeReport;

public interface TradeReportRepository extends JpaRepository<TradeReport, Long> {

	/** {@code uk_trade_report_settlement_reporter}로 찾는다. */
	boolean existsBySettlementIdAndReporterId(Long settlementId, Long reporterId);

}
