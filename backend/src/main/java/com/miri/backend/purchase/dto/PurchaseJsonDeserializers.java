package com.miri.backend.purchase.dto;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * 구매 요청 DTO 전용 역직렬화기. 모집·주문 요청과 같은 방식으로 형식이 다른 값을 400 INVALID_INPUT으로 거부한다(모집 정책 17장).
 * Jackson 기본 설정은 1.5를 1로, "1"을 1로, "true"나 1을 true로 바꿀 수 있다.
 */
final class PurchaseJsonDeserializers {

	private PurchaseJsonDeserializers() {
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

	static final class BooleanOnly extends ValueDeserializer<Boolean> {

		@Override
		public Boolean deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_TRUE) && !parser.hasToken(JsonToken.VALUE_FALSE)) {
				return (Boolean) context.handleUnexpectedToken(Boolean.class, parser);
			}
			return parser.getBooleanValue();
		}

	}

}
