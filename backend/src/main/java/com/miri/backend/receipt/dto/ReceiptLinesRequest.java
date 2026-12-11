package com.miri.backend.receipt.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.miri.backend.receipt.analysis.ExtractedLineV1;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 최신본 줄 수정 요청(계약서 §4 {@code PATCH /receipt/analyses/{id}/lines}). 줄 수정 객체는 모든 필드를 받으며 읽히지 않은
 * 값은 명시적 null이다. 형식 검사는 엄격 JSON 읽기와 서비스가 한다.
 */
public record ReceiptLinesRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1", maximum = "4294967295") Long receiptRevision,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0",
				maximum = "4294967295") Long expectedEditVersion,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<LineChange> lines) {

	@Schema(name = "ReceiptLinesRequestLine")
	public record LineChange(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Integer lineNo,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String normalizedMenuName,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) ExtractedLineV1.Temperature temperature,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) String sizeLabel,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) List<String> options,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true, minimum = "1",
					maximum = "999") Integer quantity,
			@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Match match) {
	}

	/** 매칭 방식. {@code mode}로 구분한다. */
	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "mode")
	@JsonSubTypes({@JsonSubTypes.Type(value = Match.Auto.class, name = "AUTO"),
			@JsonSubTypes.Type(value = Match.Select.class, name = "SELECT"),
			@JsonSubTypes.Type(value = Match.Unresolved.class, name = "UNRESOLVED"),
			@JsonSubTypes.Type(value = Match.Exclude.class, name = "EXCLUDE")})
	@Schema(name = "ReceiptLinesRequestMatch", oneOf = {Match.Auto.class, Match.Select.class, Match.Unresolved.class,
			Match.Exclude.class}, discriminatorProperty = "mode")
	public sealed interface Match {

		@Schema(name = "ReceiptLinesRequestMatchAuto")
		record Auto() implements Match {
		}

		@Schema(name = "ReceiptLinesRequestMatchSelect")
		record Select(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Long menuId,
				@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Long> optionIds) implements Match {
		}

		@Schema(name = "ReceiptLinesRequestMatchUnresolved")
		record Unresolved() implements Match {
		}

		@Schema(name = "ReceiptLinesRequestMatchExclude")
		record Exclude() implements Match {
		}

	}

}
