package com.miri.backend.participation.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * 주문 요청 DTO 전용 역직렬화기. 모집 요청과 같은 방식으로 JSON 정수 토큰만 받는다(모집 정책 17장).
 * Jackson 기본 설정은 1.5를 1로, "2"를 2로 바꾸므로 형식이 다른 값을 400 INVALID_INPUT으로 거부한다.
 */
final class OrderJsonDeserializers {

	private OrderJsonDeserializers() {
	}

	static final class IntegerOnly extends ValueDeserializer<Integer> {

		@Override
		public Integer deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
				return (Integer) context.handleUnexpectedToken(Integer.class, parser);
			}
			return parser.getIntValue();
		}

	}

	static final class LongOnly extends ValueDeserializer<Long> {

		@Override
		public Long deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
				return (Long) context.handleUnexpectedToken(Long.class, parser);
			}
			return parser.getLongValue();
		}

	}

}
