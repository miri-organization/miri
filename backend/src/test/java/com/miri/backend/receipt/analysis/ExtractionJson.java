package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;

import tools.jackson.databind.json.JsonMapper;

/** 검증기 테스트용 응답 본문 생성 도구. 기본 줄은 계약서의 정상 예시다. */
final class ExtractionJson {

	static final JsonMapper MAPPER = JsonMapper.builder().build();

	private ExtractionJson() {
	}

	static Map<String, Object> line() {
		Map<String, Object> line = new LinkedHashMap<>();
		line.put("kind", "ITEM");
		line.put("rawText", "ICE 카페 아메리카노 2");
		line.put("rawItemName", "카페 아메리카노");
		line.put("normalizedMenuName", "카페 아메리카노");
		line.put("temperature", "ICE");
		line.put("size", null);
		line.put("options", List.of());
		line.put("quantity", 2);
		line.put("issues", List.of());
		return line;
	}

	static Map<String, Object> line(Object... keyValues) {
		Map<String, Object> line = line();
		for (int i = 0; i < keyValues.length; i += 2) {
			line.put((String) keyValues[i], keyValues[i + 1]);
		}
		return line;
	}

	/** 모든 판독값이 null인 줄. */
	static Map<String, Object> emptyLine(String kind, String... issues) {
		return line("kind", kind, "rawText", null, "rawItemName", null, "normalizedMenuName", null, "temperature",
				null, "options", null, "quantity", null, "issues", List.of(issues));
	}

	static Map<String, Object> document(String coverage, List<?> lines) {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("schemaVersion", 1);
		document.put("coverage", coverage);
		document.put("lines", lines);
		return document;
	}

	@SafeVarargs
	static Map<String, Object> document(Map<String, Object>... lines) {
		return document("COMPLETE", new ArrayList<>(Arrays.asList(lines)));
	}

	static String json(Object value) {
		return MAPPER.writeValueAsString(value);
	}

	static ExtractionValidationResult validate(String json) {
		return ReceiptExtractionValidator.validate(json.getBytes(StandardCharsets.UTF_8));
	}

	static ExtractionValidationResult validate(Object document) {
		return validate(json(document));
	}

	static ReceiptExtractionV1 assertValid(Object documentOrJson) {
		ExtractionValidationResult result = documentOrJson instanceof String json ? validate(json)
				: validate(documentOrJson);
		assertThat(result).isInstanceOf(Valid.class);
		return ((Valid) result).extraction();
	}

	static void assertViolation(Object documentOrJson, ExtractionViolation violation) {
		ExtractionValidationResult result = documentOrJson instanceof String json ? validate(json)
				: validate(documentOrJson);
		assertViolation(result, violation);
	}

	static void assertViolation(ExtractionValidationResult result, ExtractionViolation violation) {
		assertThat(result).isInstanceOf(Invalid.class);
		assertThat(((Invalid) result).violation()).isEqualTo(violation);
	}

}
