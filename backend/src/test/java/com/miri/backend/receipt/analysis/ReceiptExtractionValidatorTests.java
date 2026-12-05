package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.assertValid;
import static com.miri.backend.receipt.analysis.ExtractionJson.assertViolation;
import static com.miri.backend.receipt.analysis.ExtractionJson.document;
import static com.miri.backend.receipt.analysis.ExtractionJson.emptyLine;
import static com.miri.backend.receipt.analysis.ExtractionJson.json;
import static com.miri.backend.receipt.analysis.ExtractionJson.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.receipt.analysis.ExtractedLineV1.Issue;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Kind;
import com.miri.backend.receipt.analysis.ExtractedLineV1.Temperature;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;

class ReceiptExtractionValidatorTests {

	private static final String LINE_FIELDS_JSON = """
			"kind":"ITEM","rawText":"ICE 카페 아메리카노 2","rawItemName":"카페 아메리카노",\
			"normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,"options":[],""";

	private static final List<String> LINE_FIELDS = List.of("kind", "rawText", "rawItemName", "normalizedMenuName",
			"temperature", "size", "options", "quantity", "issues");

	private static final List<String> TEXT_FIELDS = List.of("rawItemName", "normalizedMenuName", "size");

	// ---- 정상 입력과 원본 보존 ----

	@Test
	void acceptsContractExampleAndPreservesValues() {
		ReceiptExtractionV1 extraction = assertValid("""
				{"schemaVersion":1,"coverage":"COMPLETE","lines":[{"kind":"ITEM","rawText":"ICE 카페 아메리카노 2",\
				"rawItemName":"카페 아메리카노","normalizedMenuName":"카페 아메리카노","temperature":"ICE","size":null,\
				"options":[],"quantity":2,"issues":[]}]}""");

		assertThat(extraction.schemaVersion()).isEqualTo(1);
		assertThat(extraction.coverage()).isEqualTo(Coverage.COMPLETE);
		assertThat(extraction.lines()).singleElement().satisfies(line -> {
			assertThat(line.kind()).isEqualTo(Kind.ITEM);
			assertThat(line.rawText()).isEqualTo("ICE 카페 아메리카노 2");
			assertThat(line.rawItemName()).isEqualTo("카페 아메리카노");
			assertThat(line.normalizedMenuName()).isEqualTo("카페 아메리카노");
			assertThat(line.temperature()).isEqualTo(Temperature.ICE);
			assertThat(line.size()).isNull();
			assertThat(line.options()).isEmpty();
			assertThat(line.quantity()).isEqualTo(2);
			assertThat(line.issues()).isEmpty();
		});
	}

	@ParameterizedTest
	@ValueSource(strings = {"COMPLETE", "PARTIAL"})
	void acceptsReadableCoverages(String coverage) {
		assertThat(assertValid(document(coverage, List.of(line()))).coverage().name()).isEqualTo(coverage);
	}

	@ParameterizedTest
	@EnumSource(Kind.class)
	void acceptsEveryLineKind(Kind kind) {
		assertThat(assertValid(document(line("kind", kind.name()))).lines().get(0).kind()).isEqualTo(kind);
	}

	@Test
	void acceptsEveryTemperatureAndNull() {
		ReceiptExtractionV1 extraction = assertValid(
				document(line("temperature", "HOT"), line("temperature", "ICE"), line("temperature", null)));

		assertThat(extraction.lines()).extracting(ExtractedLineV1::temperature)
			.containsExactly(Temperature.HOT, Temperature.ICE, null);
	}

	@Test
	void acceptsEveryIssueOnceAndKeepsReportedOrder() {
		List<String> reversed = new ArrayList<>(Arrays.stream(Issue.values()).map(Enum::name).toList());
		Collections.reverse(reversed);

		ExtractedLineV1 line = assertValid(document(line("issues", reversed))).lines().get(0);

		assertThat(line.issues()).extracting(Enum::name).containsExactlyElementsOf(reversed);
	}

	@Test
	void acceptsNullForEveryNullableField() {
		ExtractedLineV1 line = assertValid(document(emptyLine("UNREADABLE_REGION", "CROPPED_OR_BLURRED")))
			.lines()
			.get(0);

		assertThat(line.rawText()).isNull();
		assertThat(line.rawItemName()).isNull();
		assertThat(line.normalizedMenuName()).isNull();
		assertThat(line.temperature()).isNull();
		assertThat(line.size()).isNull();
		assertThat(line.options()).isNull();
		assertThat(line.quantity()).isNull();
	}

	@Test
	void distinguishesNullOptionsFromEmptyOptions() {
		ReceiptExtractionV1 extraction = assertValid(document(line("options", null), line("options", List.of())));

		assertThat(extraction.lines().get(0).options()).isNull();
		assertThat(extraction.lines().get(1).options()).isNotNull().isEmpty();
	}

	@Test
	void preservesSurroundingWhitespaceOfReadText() {
		ExtractedLineV1 line = assertValid(document(line("rawText", "  ICE 카페 아메리카노 2 "))).lines().get(0);

		assertThat(line.rawText()).isEqualTo("  ICE 카페 아메리카노 2 ");
	}

	// ---- 필수 필드, 미지 필드 ----

	@Test
	void rejectsMissingRootField() {
		for (String field : List.of("schemaVersion", "coverage", "lines")) {
			Map<String, Object> document = document(line());
			document.remove(field);
			assertViolation(document, ExtractionViolation.MISSING_FIELD);
		}
	}

	@Test
	void rejectsMissingLineFieldEvenWhenNullable() {
		for (String field : LINE_FIELDS) {
			Map<String, Object> line = line();
			line.remove(field);
			assertViolation(document(line), ExtractionViolation.MISSING_FIELD);
		}
	}

	@Test
	void rejectsUnknownFields() {
		Map<String, Object> root = document(line());
		root.put("total", 9000);
		assertViolation(root, ExtractionViolation.UNKNOWN_FIELD);
		assertViolation(document(line("price", 4500)), ExtractionViolation.UNKNOWN_FIELD);
		assertViolation(document(line("Quantity", 2)), ExtractionViolation.UNKNOWN_FIELD);
	}

	// ---- 타입과 타입 강제 변환 ----

	@Test
	void rejectsNullForNonNullableFields() {
		Map<String, Object> root = document(line());
		for (String field : List.of("schemaVersion", "coverage", "lines")) {
			Map<String, Object> copy = new java.util.LinkedHashMap<>(root);
			copy.put(field, null);
			assertViolation(copy, ExtractionViolation.WRONG_TYPE);
		}
		assertViolation(document(line("kind", null)), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("issues", null)), ExtractionViolation.WRONG_TYPE);
	}

	@Test
	void rejectsWrongTypesWithoutCoercion() {
		assertViolation("[]", ExtractionViolation.WRONG_TYPE);
		assertViolation("\"text\"", ExtractionViolation.WRONG_TYPE);
		assertViolation(document("COMPLETE", List.of("line")), ExtractionViolation.WRONG_TYPE);
		Map<String, Object> linesAsObject = document(line());
		linesAsObject.put("lines", line());
		assertViolation(linesAsObject, ExtractionViolation.WRONG_TYPE);
		Map<String, Object> versionAsString = document(line());
		versionAsString.put("schemaVersion", "1");
		assertViolation(versionAsString, ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("quantity", "2")), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("quantity", true)), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("quantity", List.of(2))), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("rawText", 5)), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("size", true)), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("normalizedMenuName", List.of("카페 아메리카노"))),
				ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("temperature", 1)), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("kind", Map.of())), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("options", "샷 추가")), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("options", List.of(1))), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("options", Collections.singletonList(null))), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("issues", "NAME_UNCLEAR")), ExtractionViolation.WRONG_TYPE);
		assertViolation(document(line("issues", Collections.singletonList(null))), ExtractionViolation.WRONG_TYPE);
	}

	// ---- 정수 토큰 ----

	@ParameterizedTest
	@ValueSource(strings = {"2.0", "2.5", "1e2", "1E0", "2.0e0", "-0.0", "0.999e3"})
	void rejectsDecimalAndExponentQuantityTokens(String token) {
		assertViolation(lineWithQuantityToken(token), ExtractionViolation.NON_INTEGER_NUMBER);
	}

	@ParameterizedTest
	@ValueSource(strings = {"1.0", "1e0", "0.1e1"})
	void rejectsDecimalSchemaVersionToken(String token) {
		assertViolation("{\"schemaVersion\":" + token + ",\"coverage\":\"UNREADABLE\",\"lines\":[]}",
				ExtractionViolation.NON_INTEGER_NUMBER);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "2", "-1", "99999999999999999999"})
	void rejectsUnsupportedSchemaVersion(String token) {
		assertViolation("{\"schemaVersion\":" + token + ",\"coverage\":\"UNREADABLE\",\"lines\":[]}",
				ExtractionViolation.UNSUPPORTED_VALUE);
	}

	@ParameterizedTest
	@ValueSource(ints = {1, 999})
	void acceptsQuantityBoundaries(int quantity) {
		assertThat(assertValid(lineWithQuantityToken(Integer.toString(quantity))).lines().get(0).quantity())
			.isEqualTo(quantity);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-0", "-1", "1000", "2147483648", "99999999999999999999"})
	void rejectsQuantityOutOfRange(String token) {
		assertViolation(lineWithQuantityToken(token), ExtractionViolation.VALUE_OUT_OF_RANGE);
	}

	// ---- enum ----

	@Test
	void rejectsUnsupportedEnumValuesCaseSensitively() {
		assertViolation(document("complete", List.of(line())), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document("FULL", List.of(line())), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("kind", "PAYMENT")), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("kind", "item")), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("temperature", "WARM")), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("temperature", "ice")), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("temperature", "")), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("issues", List.of("PRICE_UNCLEAR"))), ExtractionViolation.UNSUPPORTED_VALUE);
		assertViolation(document(line("issues", List.of(" NAME_UNCLEAR"))), ExtractionViolation.UNSUPPORTED_VALUE);
	}

	@Test
	void rejectsDuplicateIssues() {
		assertViolation(document(line("issues", List.of("NAME_UNCLEAR", "SIZE_UNCLEAR", "NAME_UNCLEAR"))),
				ExtractionViolation.DUPLICATE_ISSUE);
	}

	// ---- 문자열 길이와 공백 ----

	@Test
	void appliesRawTextLengthBoundaries() {
		assertValid(document(line("rawText", "가".repeat(500))));
		assertViolation(document(line("rawText", "가".repeat(501))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		assertViolation(document(line("rawText", "")), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
	}

	@Test
	void appliesTextLengthBoundaries() {
		for (String field : TEXT_FIELDS) {
			assertValid(document(line(field, "a".repeat(160))));
			assertViolation(document(line(field, "a".repeat(161))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
			assertViolation(document(line(field, "")), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		}
	}

	@Test
	void appliesOptionLengthBoundaries() {
		assertValid(document(line("options", List.of("샷".repeat(100)))));
		assertViolation(document(line("options", List.of("샷".repeat(101)))),
				ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		assertViolation(document(line("options", List.of(""))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
	}

	@Test
	void countsLengthInCodePoints() {
		String emoji = "😀";
		assertValid(document(line("size", emoji.repeat(160))));
		assertViolation(document(line("size", emoji.repeat(161))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
	}

	@ParameterizedTest
	@ValueSource(strings = {" ", "   ", "\t", "\n\r", " ", "　", " ", "​", "﻿", " ",
			"\u0000", " ​　 "})
	void rejectsBlankLikeStringsInEveryTextField(String blank) {
		assertViolation(document(line("rawText", blank)), ExtractionViolation.BLANK_STRING);
		for (String field : TEXT_FIELDS) {
			assertViolation(document(line(field, blank)), ExtractionViolation.BLANK_STRING);
		}
		assertViolation(document(line("options", List.of("샷 추가", blank))), ExtractionViolation.BLANK_STRING);
	}

	@Test
	void rejectsUnpairedSurrogateEscapes() {
		assertViolation(lineWithRawTextEscape("\\uD800"), ExtractionViolation.INVALID_UNICODE);
		assertViolation(lineWithRawTextEscape("\\uDC00abc"), ExtractionViolation.INVALID_UNICODE);
		assertViolation(lineWithRawTextEscape("abc\\uD83D"), ExtractionViolation.INVALID_UNICODE);
		assertThat(assertValid(lineWithRawTextEscape("\\uD83D\\uDE00 아메리카노")).lines().get(0).rawText())
			.isEqualTo("😀 아메리카노");
	}

	// ---- 배열 크기 ----

	@Test
	void appliesLinesSizeBoundary() {
		assertThat(assertValid(document("COMPLETE", Collections.nCopies(100, line()))).lines()).hasSize(100);
		assertViolation(document("COMPLETE", Collections.nCopies(101, line())), ExtractionViolation.TOO_MANY_ITEMS);
	}

	@Test
	void appliesOptionsSizeBoundary() {
		assertThat(assertValid(document(line("options", Collections.nCopies(16, "샷 추가")))).lines().get(0).options())
			.hasSize(16);
		assertViolation(document(line("options", Collections.nCopies(17, "샷 추가"))),
				ExtractionViolation.TOO_MANY_ITEMS);
	}

	// ---- coverage와 lines ----

	@Test
	void reportsUnreadableAsImageUnreadable() {
		var result = ExtractionJson.validate("{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[]}");

		assertViolation(result, ExtractionViolation.UNREADABLE);
		assertThat(((Invalid) result).failureCode()).isEqualTo(AnalysisFailureCode.IMAGE_UNREADABLE);
	}

	@Test
	void rejectsCoverageAndLinesMismatchAsInvalidResponse() {
		assertViolation(document("UNREADABLE", List.of(line())), ExtractionViolation.COVERAGE_LINES_MISMATCH);
		assertViolation(document("COMPLETE", List.of()), ExtractionViolation.COVERAGE_LINES_MISMATCH);
		assertViolation(document("PARTIAL", List.of()), ExtractionViolation.COVERAGE_LINES_MISMATCH);
	}

	@Test
	void structuralErrorsTakePrecedenceOverUnreadable() {
		assertViolation("{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[],\"reason\":\"blurred\"}",
				ExtractionViolation.UNKNOWN_FIELD);
		assertViolation("{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\"}", ExtractionViolation.MISSING_FIELD);
		assertViolation("{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[]} {}",
				ExtractionViolation.TRAILING_CONTENT);
	}

	// ---- 크기, 깊이, 인코딩, 문법 선행 검사 ----

	@Test
	void appliesResponseSizeBoundary() {
		String valid = json(document(line()));
		int limit = 256 * 1024;
		String atLimit = valid + " ".repeat(limit - valid.getBytes(StandardCharsets.UTF_8).length);

		assertThat(atLimit.getBytes(StandardCharsets.UTF_8)).hasSize(limit);
		assertValid(atLimit);
		assertViolation(atLimit + " ", ExtractionViolation.RESPONSE_TOO_LARGE);
	}

	@Test
	void checksSizeBeforeEncoding() {
		byte[] oversized = new byte[256 * 1024 + 1];
		Arrays.fill(oversized, (byte) 0xFF);

		assertViolation(ReceiptExtractionValidator.validate(oversized), ExtractionViolation.RESPONSE_TOO_LARGE);
	}

	@Test
	void appliesNestingDepthBoundary() {
		// 루트 객체가 깊이 1이므로 배열 15개를 더하면 16, 16개를 더하면 17이다.
		assertViolation(nestedUnknownField(15), ExtractionViolation.UNKNOWN_FIELD);
		assertViolation(nestedUnknownField(16), ExtractionViolation.NESTING_TOO_DEEP);
		assertViolation("[".repeat(16) + "]".repeat(16), ExtractionViolation.WRONG_TYPE);
		assertViolation("[".repeat(17) + "]".repeat(17), ExtractionViolation.NESTING_TOO_DEEP);
		assertViolation("[".repeat(10_000), ExtractionViolation.NESTING_TOO_DEEP);
	}

	@Test
	void rejectsMalformedUtf8() {
		byte[] prefix = "{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{\"kind\":\"ITEM\",\"rawText\":\""
			.getBytes(StandardCharsets.UTF_8);
		byte[][] malformed = {{(byte) 0x80}, {(byte) 0xE3, (byte) 0x82}, {(byte) 0xC0, (byte) 0xAF},
				{(byte) 0xE0, (byte) 0x80, (byte) 0xAF}, {(byte) 0xED, (byte) 0xA0, (byte) 0x80},
				{(byte) 0xF4, (byte) 0x90, (byte) 0x80, (byte) 0x80}, {(byte) 0xF8, (byte) 0x88, (byte) 0x80},
				{(byte) 0xFF}};
		for (byte[] sequence : malformed) {
			ByteArrayOutputStream body = new ByteArrayOutputStream();
			body.writeBytes(prefix);
			body.writeBytes(sequence);
			body.writeBytes("\"}]}".getBytes(StandardCharsets.UTF_8));
			assertViolation(ReceiptExtractionValidator.validate(body.toByteArray()), ExtractionViolation.MALFORMED_UTF8);
		}
	}

	@Test
	void rejectsMalformedJson() {
		String valid = json(document(line()));
		List<String> malformed = List.of("", " \n\t", "﻿" + valid, valid.substring(0, valid.length() - 1),
				"{'schemaVersion':1}", "{schemaVersion:1}", "{\"schemaVersion\":1,}", "{\"schemaVersion\":01}",
				"{\"schemaVersion\":NaN}", "// comment\n" + valid, "{\"rawText\":\"line\nbreak\"}");
		for (String json : malformed) {
			assertViolation(json, ExtractionViolation.MALFORMED_JSON);
		}
	}

	@Test
	void rejectsDuplicateKeys() {
		assertViolation("{\"schemaVersion\":1,\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[]}",
				ExtractionViolation.DUPLICATE_KEY);
		assertViolation("{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{" + LINE_FIELDS_JSON
				+ "\"quantity\":2,\"quantity\":1,\"issues\":[]}]}", ExtractionViolation.DUPLICATE_KEY);
		assertViolation("{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{" + LINE_FIELDS_JSON
				+ "\"quantity\":2,\"issues\":[],\"issues\":[]}]}", ExtractionViolation.DUPLICATE_KEY);
	}

	@Test
	void allowsSameKeysInDifferentObjects() {
		assertThat(assertValid(document(line(), line())).lines()).hasSize(2);
	}

	@Test
	void rejectsAdditionalDocumentsAndTrailingContent() {
		String valid = json(document(line()));
		for (String suffix : List.of(valid, " {}", "\n1", " null", " x", "]", ",")) {
			assertViolation(valid + suffix, ExtractionViolation.TRAILING_CONTENT);
		}
		assertValid(valid + " \n\t\r");
	}

	// ---- 의미 검증: 근거 원문 ----

	@Test
	void rejectsReadValuesWithoutRawText() {
		List<Object[]> readings = List.of(new Object[] {"rawItemName", "카페 아메리카노"},
				new Object[] {"normalizedMenuName", "카페 아메리카노"}, new Object[] {"temperature", "ICE"},
				new Object[] {"size", "L"}, new Object[] {"options", List.of()}, new Object[] {"options", List.of("샷 추가")},
				new Object[] {"quantity", 1});
		for (Object[] reading : readings) {
			Map<String, Object> line = emptyLine("ITEM");
			line.put((String) reading[0], reading[1]);
			assertViolation(document(line), ExtractionViolation.MISSING_EVIDENCE);
		}
	}

	@Test
	void acceptsLinesWithoutReadValuesOrWithEvidence() {
		assertValid(document(emptyLine("ITEM", "NAME_UNCLEAR"), emptyLine("UNASSIGNED_OPTION"),
				emptyLine("UNREADABLE_REGION", "CROPPED_OR_BLURRED")));
		assertValid(document(line("kind", "UNASSIGNED_OPTION", "rawText", "+샷 추가", "rawItemName", null,
				"normalizedMenuName", null, "temperature", null, "options", List.of("샷 추가"), "quantity", null,
				"issues", List.of("OPTION_ATTACHMENT_UNCLEAR"))));
	}

	@Test
	void mapsEveryViolationToContractFailureCode() {
		for (ExtractionViolation violation : ExtractionViolation.values()) {
			AnalysisFailureCode expected = violation == ExtractionViolation.UNREADABLE
					? AnalysisFailureCode.IMAGE_UNREADABLE : AnalysisFailureCode.INVALID_RESPONSE;
			assertThat(new Invalid(violation).failureCode()).as(violation.name()).isEqualTo(expected);
		}
	}

	private static String lineWithQuantityToken(String token) {
		return "{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{" + LINE_FIELDS_JSON + "\"quantity\":"
				+ token + ",\"issues\":[]}]}";
	}

	private static String lineWithRawTextEscape(String escapedRawText) {
		return "{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{\"kind\":\"ITEM\",\"rawText\":\""
				+ escapedRawText + "\",\"rawItemName\":null,\"normalizedMenuName\":null,\"temperature\":null,"
				+ "\"size\":null,\"options\":null,\"quantity\":null,\"issues\":[]}]}";
	}

	private static String nestedUnknownField(int arrays) {
		return "{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[],\"x\":" + "[".repeat(arrays)
				+ "]".repeat(arrays) + "}";
	}

}
