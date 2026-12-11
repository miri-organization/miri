package com.miri.backend.receipt.dto;

import com.miri.backend.receipt.domain.ReceiptAnalysis;

/** 분석 접수 응답(계약서 §4 {@code POST /receipt/analyses}). */
public record ReceiptAnalysisAccepted(long analysisId, long receiptRevision, ReceiptAnalysis.Status status) {

	public static ReceiptAnalysisAccepted of(ReceiptAnalysis analysis) {
		return new ReceiptAnalysisAccepted(analysis.getId(), analysis.getReceiptRevision(), analysis.getStatus());
	}

	/** 아직 진행 중인 작업이면 202, 끝난 작업의 재전송이면 200이다. */
	public boolean active() {
		return status == ReceiptAnalysis.Status.PENDING || status == ReceiptAnalysis.Status.RUNNING;
	}

}
