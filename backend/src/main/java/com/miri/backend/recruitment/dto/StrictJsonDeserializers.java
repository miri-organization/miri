package com.miri.backend.recruitment.dto;

import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/**
 * 모집 요청 DTO 전용 역직렬화기. Jackson 기본 설정은 30.9를 30으로, "30"을 30으로, 숫자 타임스탬프를 시각으로 바꾸므로
 * 형식이 다른 값이 정상 값처럼 저장될 수 있다. 전역 설정을 바꾸지 않고 필요한 필드에만 붙인다.
 * 형식이 맞지 않으면 Jackson 예외가 HttpMessageNotReadableException이 되어 400 INVALID_INPUT으로 응답한다.
 * null은 이 역직렬화기를 거치지 않으므로 필수 여부는 {@code @NotNull}이 검사한다.
 */
final class StrictJsonDeserializers {

	private StrictJsonDeserializers() {
	}

	/** JSON 정수 토큰만 받는다. int 범위를 넘으면 Jackson이 거부한다. */
	static final class IntegerOnly extends ValueDeserializer<Integer> {

		@Override
		public Integer deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
				return (Integer) context.handleUnexpectedToken(Integer.class, parser);
			}
			return parser.getIntValue();
		}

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

	/** JSON boolean 토큰만 받는다. "true"와 1을 거부한다(구매 정책 11장 I9). */
	static final class BooleanOnly extends ValueDeserializer<Boolean> {

		@Override
		public Boolean deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_TRUE) && !parser.hasToken(JsonToken.VALUE_FALSE)) {
				return (Boolean) context.handleUnexpectedToken(Boolean.class, parser);
			}
			return parser.getBooleanValue();
		}

	}

	/** JSON 문자열 토큰만 받는다. 기본 설정은 123과 true를 "123", "true"로 바꾼다. 문자열 "123"은 그대로 받는다. */
	static final class StringOnly extends ValueDeserializer<String> {

		@Override
		public String deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_STRING)) {
				return (String) context.handleUnexpectedToken(String.class, parser);
			}
			return parser.getString();
		}

	}

	/** 오프셋이 있는 ISO-8601 문자열만 받는다(예: 2026-12-01T14:30:00+09:00, 2026-12-01T05:30:00Z). */
	static final class OffsetDateTimeOnly extends ValueDeserializer<OffsetDateTime> {

		@Override
		public OffsetDateTime deserialize(JsonParser parser, DeserializationContext context) {
			if (!parser.hasToken(JsonToken.VALUE_STRING)) {
				return (OffsetDateTime) context.handleUnexpectedToken(OffsetDateTime.class, parser);
			}
			String text = parser.getString();
			try {
				return OffsetDateTime.parse(text, DateTimeFormatter.ISO_OFFSET_DATE_TIME);
			}
			catch (DateTimeParseException exception) {
				return (OffsetDateTime) context.handleWeirdStringValue(OffsetDateTime.class, text,
						"오프셋이 있는 ISO-8601 시각이어야 한다");
			}
		}

	}

}
