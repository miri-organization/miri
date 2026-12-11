package com.miri.backend.receipt.analysis;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;

import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 모델 응답 본문의 구조 검증(계약서 §3). 다음 순서로 검사하고 첫 위반에서 멈춘다.
 *
 * <ol>
 * <li>선행 검사: 256 KiB 상한, 엄격한 UTF-8 해석, 토큰 단위의 깊이 16·중복 키·추가 문서 검사</li>
 * <li>JSON Schema V1과 같은 구조 검사: 필수·미지 필드, 타입, enum·상수, 길이·범위, 배열 크기, 중복 이슈,
 * {@code coverage}와 {@code lines}의 관계</li>
 * <li>스키마로 표현할 수 없는 추가 검사: 정수 필드의 소수·지수 토큰, 공백뿐인 문자열, 짝 없는 서로게이트</li>
 * </ol>
 *
 * <p>스키마 검사는 의존성을 추가하지 않고 직접 구현한다. 정수 토큰과 공백 문자열처럼 스키마 밖의 엄격한 검사가 어차피
 * 필요하고, 응답 하나의 구조가 작기 때문이다. 리소스의 JSON Schema와 같은 판정을 내리는지는 테스트에서 JSON Schema
 * 검증기로 대조한다. Spring의 전역 {@code JsonMapper}를 쓰지 않으므로 기존 API의 Jackson 설정에 영향을 주지 않는다.
 * Jackson 예외 메시지에는 응답 일부가 들어 있으므로 보관하거나 기록하지 않고 위반 종류로만 바꾼다.
 */
final class ReceiptExtractionParser {

	static final int MAX_RESPONSE_BYTES = 256 * 1024;

	static final int MAX_NESTING_DEPTH = 16;

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final List<String> ROOT_FIELDS = List.of("schemaVersion", "coverage", "lines");

	private static final List<String> LINE_FIELDS = List.of("kind", "rawText", "rawItemName", "normalizedMenuName",
			"temperature", "size", "options", "quantity", "issues");

	private static final Set<String> ARRAY_SCOPE = Set.of();

	private ReceiptExtractionParser() {
	}

	static ReceiptExtractionV1 parse(byte[] jsonUtf8) {
		if (jsonUtf8.length > MAX_RESPONSE_BYTES) {
			throw new Rejection(ExtractionViolation.RESPONSE_TOO_LARGE);
		}
		String text = decodeUtf8(jsonUtf8);
		// RFC 8259는 BOM을 JSON 텍스트의 일부로 보지 않는다. 공급자 어댑터가 정규화하지 않은 본문은 거절한다.
		if (text.startsWith("﻿")) {
			throw new Rejection(ExtractionViolation.MALFORMED_JSON);
		}
		checkTokens(text);
		JsonNode root;
		try {
			root = MAPPER.readTree(text);
		}
		catch (JacksonException ex) {
			throw new Rejection(ExtractionViolation.MALFORMED_JSON);
		}
		return readExtraction(root);
	}

	private static String decodeUtf8(byte[] bytes) {
		// Java의 UTF-8 디코더는 잘린 시퀀스, 과잉 길이 인코딩, 서로게이트 인코딩, U+10FFFF 초과를 모두 오류로 본다.
		try {
			return StandardCharsets.UTF_8.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes))
				.toString();
		}
		catch (CharacterCodingException ex) {
			throw new Rejection(ExtractionViolation.MALFORMED_UTF8);
		}
	}

	/** 트리를 만들기 전에 토큰을 끝까지 읽어 깊이, 중복 키, 추가 문서를 검사한다. 깊이는 루트 값을 1로 센다. */
	private static void checkTokens(String text) {
		try (JsonParser parser = MAPPER.createParser(text)) {
			Deque<Set<String>> scopes = new ArrayDeque<>();
			JsonToken token = parser.nextToken();
			while (true) {
				if (token == null) {
					// 빈 본문이거나 닫히지 않은 채 끝난 본문
					throw new Rejection(ExtractionViolation.MALFORMED_JSON);
				}
				switch (token) {
					case START_OBJECT -> enter(scopes, new HashSet<>());
					case START_ARRAY -> enter(scopes, ARRAY_SCOPE);
					case END_OBJECT, END_ARRAY -> scopes.pop();
					case PROPERTY_NAME -> {
						if (!scopes.element().add(parser.currentName())) {
							throw new Rejection(ExtractionViolation.DUPLICATE_KEY);
						}
					}
					default -> {
					}
				}
				if (scopes.isEmpty()) {
					break;
				}
				token = parser.nextToken();
			}
			checkNoTrailingContent(parser);
		}
		catch (JacksonException ex) {
			throw new Rejection(ExtractionViolation.MALFORMED_JSON);
		}
	}

	private static void enter(Deque<Set<String>> scopes, Set<String> scope) {
		scopes.push(scope);
		if (scopes.size() > MAX_NESTING_DEPTH) {
			throw new Rejection(ExtractionViolation.NESTING_TOO_DEEP);
		}
	}

	private static void checkNoTrailingContent(JsonParser parser) {
		try {
			if (parser.nextToken() != null) {
				throw new Rejection(ExtractionViolation.TRAILING_CONTENT);
			}
		}
		catch (JacksonException ex) {
			// 첫 값을 다 읽은 뒤의 문법 오류도 추가 내용이다.
			throw new Rejection(ExtractionViolation.TRAILING_CONTENT);
		}
	}

	private static ReceiptExtractionV1 readExtraction(JsonNode root) {
		checkObject(root, ROOT_FIELDS);
		JsonNode version = integerToken(root.get("schemaVersion"), false);
		if (!version.canConvertToInt() || version.intValue() != ReceiptExtractionV1.SCHEMA_VERSION) {
			throw new Rejection(ExtractionViolation.UNSUPPORTED_VALUE);
		}
		Coverage coverage = enumValue(root.get("coverage"), Coverage.class, false);
		JsonNode linesNode = arrayNode(root.get("lines"), ReceiptExtractionV1.MAX_LINES, false);
		List<ExtractedLineV1> lines = new ArrayList<>(linesNode.size());
		for (JsonNode line : linesNode) {
			lines.add(readLine(line));
		}
		// 스키마의 if/then/else: UNREADABLE은 빈 목록, 그 밖의 판독 범위는 한 줄 이상.
		if ((coverage == Coverage.UNREADABLE) != lines.isEmpty()) {
			throw new Rejection(ExtractionViolation.COVERAGE_LINES_MISMATCH);
		}
		return new ReceiptExtractionV1(ReceiptExtractionV1.SCHEMA_VERSION, coverage, lines);
	}

	private static ExtractedLineV1 readLine(JsonNode line) {
		checkObject(line, LINE_FIELDS);
		Kind kind = enumValue(line.get("kind"), Kind.class, false);
		String rawText = text(line.get("rawText"), ExtractedLineV1.MAX_RAW_TEXT_LENGTH, true);
		String rawItemName = text(line.get("rawItemName"), ExtractedLineV1.MAX_TEXT_LENGTH, true);
		String normalizedMenuName = text(line.get("normalizedMenuName"), ExtractedLineV1.MAX_TEXT_LENGTH, true);
		Temperature temperature = enumValue(line.get("temperature"), Temperature.class, true);
		String size = text(line.get("size"), ExtractedLineV1.MAX_TEXT_LENGTH, true);
		List<String> options = options(line.get("options"));
		Integer quantity = quantity(line.get("quantity"));
		List<Issue> issues = issues(line.get("issues"));
		return new ExtractedLineV1(kind, rawText, rawItemName, normalizedMenuName, temperature, size, options,
				quantity, issues);
	}

	/** {@code additionalProperties: false}와 {@code required}. 값이 null인 필드는 존재하는 필드다. */
	private static void checkObject(JsonNode node, List<String> fields) {
		if (!node.isObject()) {
			throw new Rejection(ExtractionViolation.WRONG_TYPE);
		}
		for (String name : node.propertyNames()) {
			if (!fields.contains(name)) {
				throw new Rejection(ExtractionViolation.UNKNOWN_FIELD);
			}
		}
		for (String field : fields) {
			if (!node.has(field)) {
				throw new Rejection(ExtractionViolation.MISSING_FIELD);
			}
		}
	}

	private static List<String> options(JsonNode node) {
		JsonNode array = arrayNode(node, ExtractedLineV1.MAX_OPTIONS, true);
		if (array == null) {
			return null;
		}
		List<String> options = new ArrayList<>(array.size());
		for (JsonNode option : array) {
			options.add(text(option, ExtractedLineV1.MAX_OPTION_LENGTH, false));
		}
		return options;
	}

	private static Integer quantity(JsonNode node) {
		JsonNode quantity = integerToken(node, true);
		if (quantity == null) {
			return null;
		}
		if (!quantity.canConvertToInt() || quantity.intValue() < ExtractedLineV1.MIN_QUANTITY
				|| quantity.intValue() > ExtractedLineV1.MAX_QUANTITY) {
			throw new Rejection(ExtractionViolation.VALUE_OUT_OF_RANGE);
		}
		return quantity.intValue();
	}

	private static List<Issue> issues(JsonNode node) {
		JsonNode array = arrayNode(node, Integer.MAX_VALUE, false);
		Set<Issue> seen = EnumSet.noneOf(Issue.class);
		List<Issue> issues = new ArrayList<>(array.size());
		for (JsonNode element : array) {
			Issue issue = enumValue(element, Issue.class, false);
			if (!seen.add(issue)) {
				throw new Rejection(ExtractionViolation.DUPLICATE_ISSUE);
			}
			issues.add(issue);
		}
		return issues;
	}

	private static JsonNode arrayNode(JsonNode node, int maxItems, boolean nullable) {
		if (node.isNull() && nullable) {
			return null;
		}
		if (!node.isArray()) {
			throw new Rejection(ExtractionViolation.WRONG_TYPE);
		}
		if (node.size() > maxItems) {
			throw new Rejection(ExtractionViolation.TOO_MANY_ITEMS);
		}
		return node;
	}

	/** JSON 정수 토큰만 받는다. 스키마의 {@code integer}는 {@code 2.0}과 {@code 1e2}도 정수로 보므로 따로 거절한다. */
	private static JsonNode integerToken(JsonNode node, boolean nullable) {
		if (node.isNull() && nullable) {
			return null;
		}
		if (!node.isNumber()) {
			throw new Rejection(ExtractionViolation.WRONG_TYPE);
		}
		if (!node.isIntegralNumber()) {
			throw new Rejection(ExtractionViolation.NON_INTEGER_NUMBER);
		}
		return node;
	}

	private static <E extends Enum<E>> E enumValue(JsonNode node, Class<E> type, boolean nullable) {
		if (node.isNull() && nullable) {
			return null;
		}
		if (!node.isString()) {
			throw new Rejection(ExtractionViolation.WRONG_TYPE);
		}
		String value = node.stringValue();
		for (E constant : type.getEnumConstants()) {
			if (constant.name().equals(value)) {
				return constant;
			}
		}
		throw new Rejection(ExtractionViolation.UNSUPPORTED_VALUE);
	}

	/** 길이는 JSON Schema와 MySQL {@code VARCHAR}처럼 코드 포인트로 센다. */
	private static String text(JsonNode node, int maxLength, boolean nullable) {
		if (node.isNull() && nullable) {
			return null;
		}
		if (!node.isString()) {
			throw new Rejection(ExtractionViolation.WRONG_TYPE);
		}
		String value = node.stringValue();
		if (!wellFormed(value)) {
			throw new Rejection(ExtractionViolation.INVALID_UNICODE);
		}
		int length = value.codePointCount(0, value.length());
		if (length < 1 || length > maxLength) {
			throw new Rejection(ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		}
		if (blank(value)) {
			throw new Rejection(ExtractionViolation.BLANK_STRING);
		}
		return value;
	}

	/** {@code \uD800}처럼 짝이 없는 서로게이트 이스케이프는 UTF-8과 utf8mb4로 저장할 수 없다. */
	private static boolean wellFormed(String value) {
		for (int i = 0; i < value.length(); i++) {
			char ch = value.charAt(i);
			if (Character.isHighSurrogate(ch) && i + 1 < value.length()
					&& Character.isLowSurrogate(value.charAt(i + 1))) {
				i++;
			}
			else if (Character.isSurrogate(ch)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * 눈에 보이는 글자가 없는 문자열. {@code String.isBlank()}가 공백으로 보지 않는 NBSP(U+00A0), 전각 공백(U+3000),
	 * 제로폭 공백(U+200B) 같은 서식 문자와 제어 문자만으로 된 값도 판독 근거가 될 수 없으므로 함께 거절한다.
	 */
	private static boolean blank(String value) {
		return value.codePoints()
			.allMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp) || Character.isISOControl(cp)
					|| Character.getType(cp) == Character.FORMAT);
	}

	/** 검증 위반. 응답 내용을 담지 않고 스택 추적도 만들지 않는다. */
	static final class Rejection extends RuntimeException {

		private final ExtractionViolation violation;

		Rejection(ExtractionViolation violation) {
			super(violation.name(), null, false, false);
			this.violation = violation;
		}

		ExtractionViolation violation() {
			return violation;
		}

	}

}
