package com.miri.backend.receipt.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/** 분석 접수 요청(계약서 §4). 현재 이미지 리비전을 명시한다. */
public record ReceiptAnalysisRequest(
		@Schema(example = "1", minimum = "1", maximum = "4294967295",
				requiredMode = Schema.RequiredMode.REQUIRED) Long receiptRevision) {
}
