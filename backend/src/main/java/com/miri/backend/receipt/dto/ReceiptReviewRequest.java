package com.miri.backend.receipt.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 최신본 검토 요청(계약서 §4 {@code PATCH /receipt/analyses/{id}/reviews}). {@code resolution}이 null이면 대상의 검토를
 * 지운다. 필드는 생략할 수 없다.
 */
public record ReceiptReviewRequest(
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "1", maximum = "4294967295") Long receiptRevision,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, minimum = "0",
				maximum = "4294967295") Long expectedEditVersion,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Target> targets,
		@Schema(requiredMode = Schema.RequiredMode.REQUIRED, nullable = true) Resolution resolution) {

	/** 검토 대상. 미연결 줄 또는 불일치·확인 불가 비교 항목이다. */
	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
	@JsonSubTypes({@JsonSubTypes.Type(value = Target.Line.class, name = "LINE"),
			@JsonSubTypes.Type(value = Target.Comparison.class, name = "COMPARISON")})
	@Schema(name = "ReceiptReviewRequestTarget", oneOf = {Target.Line.class, Target.Comparison.class},
			discriminatorProperty = "type")
	public sealed interface Target {

		@Schema(name = "ReceiptReviewRequestTargetLine")
		record Line(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) Integer lineNo) implements Target {
		}

		@Schema(name = "ReceiptReviewRequestTargetComparison")
		record Comparison(@Schema(requiredMode = Schema.RequiredMode.REQUIRED,
				pattern = "^[0-9a-f]{64}$") String targetKey) implements Target {
		}

	}

	/** 검토 내용. 메모는 앞뒤 공백 제거 후 1~500자다. */
	@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "type")
	@JsonSubTypes({@JsonSubTypes.Type(value = Resolution.Note.class, name = "NOTE"),
			@JsonSubTypes.Type(value = Resolution.GroupNote.class, name = "GROUP_NOTE"),
			@JsonSubTypes.Type(value = Resolution.Shortage.class, name = "SHORTAGE")})
	@Schema(name = "ReceiptReviewRequestResolution",
			oneOf = {Resolution.Note.class, Resolution.GroupNote.class, Resolution.Shortage.class},
			discriminatorProperty = "type")
	public sealed interface Resolution {

		/** 대상 하나의 설명. */
		@Schema(name = "ReceiptReviewRequestNote")
		record Note(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 500) String note)
				implements Resolution {
		}

		/** 확인 불가 대상 2개 이상의 공통 설명. 서버가 그룹 ID를 붙인다. */
		@Schema(name = "ReceiptReviewRequestGroupNote")
		record GroupNote(@Schema(requiredMode = Schema.RequiredMode.REQUIRED, maxLength = 500) String note)
				implements Resolution {
		}

		/** 확정된 부족분을 같은 조합 주문 품목의 실제 구매 수량·미구매 사유로 설명한다. */
		@Schema(name = "ReceiptReviewRequestShortage")
		record Shortage(@Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<Long> orderItemIds)
				implements Resolution {
		}

	}

}
