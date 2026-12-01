package com.miri.backend.receipt.dto;

import java.time.Instant;

public record ReceiptResponse(Long receiptId, long lastRevision, Image image, LatestAttempt latestAttempt,
		Long effectiveAnalysisId, boolean analysisEditable, int remainingCalls) {

	public enum Availability {
		AVAILABLE, EXPIRED
	}

	public record Image(long revision, Availability availability, String contentType, int byteSize,
			int width, int height, Instant uploadedAt, Instant expiresAt) {
	}

	public record LatestAttempt(long analysisId, String status, String failureCode, String invalidationCode) {
	}

	public record Registered(long receiptId, long revision, Instant uploadedAt) {
	}

}
