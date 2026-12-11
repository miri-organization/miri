package com.miri.backend.purchase.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 구매 확정 모드(Task 8-2 계약서 §4). 본문이 없으면 기존과 같은 수동 확정이다. {@code {}}, 지원하지 않는 모드, 알 수 없는
 * 필드는 400이다.
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "mode")
@JsonSubTypes({@JsonSubTypes.Type(value = PurchaseConfirmRequest.Manual.class, name = "MANUAL"),
		@JsonSubTypes.Type(value = PurchaseConfirmRequest.AiAssisted.class, name = "AI_ASSISTED")})
@Schema(oneOf = {PurchaseConfirmRequest.Manual.class, PurchaseConfirmRequest.AiAssisted.class},
		discriminatorProperty = "mode")
public sealed interface PurchaseConfirmRequest {

	@Schema(name = "PurchaseConfirmRequestManual")
	record Manual() implements PurchaseConfirmRequest {
	}

	/** 분석 결과를 활용한 확정. 확인한 최신 유효 분석과 두 버전을 함께 보낸다. */
	@Schema(name = "PurchaseConfirmRequestAiAssisted")
	record AiAssisted(
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1",
					maximum = "4294967295") Long receiptRevision,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1") Long analysisId,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0",
					maximum = "4294967295") Long comparisonVersion,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0",
					maximum = "4294967295") Long editVersion) implements PurchaseConfirmRequest {
	}

}
