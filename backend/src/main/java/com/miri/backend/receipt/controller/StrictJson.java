package com.miri.backend.receipt.controller;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import tools.jackson.core.JacksonException;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * 영수증 분석·검토·구매 확정 모드 요청 본문 전용 JSON 읽기(계약서 §4 "새 JSON DTO에서 미지 필드·중복 키·타입 강제 변환은 거절한다").
 *
 * <p>전역 Jackson 설정을 바꾸지 않고 이 요청들에만 엄격한 규칙을 쓴다. 키 중복, 알 수 없는 필드, 빠진 필드(명시적 null은
 * 허용), 문자열·실수·불리언 사이의 변환, 숫자로 쓴 열거값, 본문 뒤 추가 토큰을 모두 400 {@code INVALID_INPUT}으로 거절한다.
 */
public final class StrictJson {

	private static final JsonMapper MAPPER = JsonMapper.builder()
			.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
			.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.enable(DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES)
			.enable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
			.enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
			.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
			.disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
			.enable(EnumFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
			.build();

	private StrictJson() {
	}

	public static <T> T read(byte[] body, Class<T> type) {
		if (body == null || body.length == 0) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		try {
			T value = MAPPER.readValue(body, type);
			if (value == null) {
				throw new BusinessException(ErrorCode.INVALID_INPUT);
			}
			return value;
		} catch (JacksonException | IllegalArgumentException invalid) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
	}

}
