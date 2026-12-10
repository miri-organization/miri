package com.miri.backend.report.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * 신고 요청 DTO 전용 역직렬화기. 모집·주문 DTO와 같은 규칙으로, Jackson 기본 변환(123 → "123", "12" → 12)을 막는다.
 * 형식이 맞지 않으면 400 {@code INVALID_INPUT}이다. null은 거치지 않으므로 필수 여부는 {@code @NotNull}이 검사한다.
 */
final class ReportJsonDeserializers {

	private ReportJsonDeserializers() {
	}

	/** JSON 정수 토큰만 받는다. */
	static final class LongOnly extends ValueDeserializer<Long> {

		@Override
		public Long deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
				return (Long) context.handleUnexpectedToken(Long.class, parser);
			}
			return parser.getLongValue();
		}

	}

	/** JSON 문자열 토큰만 받는다. */
	static final class StringOnly extends ValueDeserializer<String> {

		@Override
		public String deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_STRING)) {
				return (String) context.handleUnexpectedToken(String.class, parser);
			}
			return parser.getString();
		}

	}

}
