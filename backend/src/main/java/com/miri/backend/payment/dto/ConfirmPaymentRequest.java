package com.miri.backend.payment.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * 결제 승인 요청(A2). 결제창 복귀 쿼리의 {@code paymentKey}와 {@code amount}를 그대로 보낸다. 금액은 서버 저장 금액과 같은지
 * 비교만 하고 저장하지 않는다(위변조 방지).
 */
public record ConfirmPaymentRequest(
		@Schema(description = "결제창 복귀 쿼리의 paymentKey", example = "tgen_20261216abcd")
		@NotNull @Size(min = 1, max = 200) @Pattern(regexp = "[\\x21-\\x7E]+") String paymentKey,
		@Schema(description = "결제창 복귀 쿼리의 amount. 서버 저장 금액과 다르면 409", example = "9000")
		@NotNull @JsonDeserialize(using = IntegerOnly.class) Integer amount) {

	/** 숫자 필드는 JSON 정수 토큰만 받는다(모집 정책 17장과 같은 방식). */
	static final class IntegerOnly extends ValueDeserializer<Integer> {

		@Override
		public Integer deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
				return (Integer) context.handleUnexpectedToken(Integer.class, parser);
			}
			return parser.getIntValue();
		}

	}

}
