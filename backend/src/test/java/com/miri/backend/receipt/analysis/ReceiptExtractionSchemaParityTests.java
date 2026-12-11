package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.MAPPER;
import static com.miri.backend.receipt.analysis.ExtractionJson.document;
import static com.miri.backend.receipt.analysis.ExtractionJson.emptyLine;
import static com.miri.backend.receipt.analysis.ExtractionJson.json;
import static com.miri.backend.receipt.analysis.ExtractionJson.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.miri.backend.receipt.analysis.ExtractionValidationResult.Invalid;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import tools.jackson.databind.JsonNode;

/**
 * 직접 구현한 구조 검사가 리소스의 JSON Schema V1(계약서 §3 원문)과 같은 판정을 내리는지 JSON Schema 검증기로 대조한다.
 * 스키마로 표현할 수 없는 추가 검사는 스키마가 통과시키는 입력을 검증기만 거절하는지 확인한다.
 */
class ReceiptExtractionSchemaParityTests {

	/** 스키마는 통과시키지만 계약서가 별도로 요구하는 검사. */
	private static final Set<ExtractionViolation> BEYOND_SCHEMA = EnumSet.of(ExtractionViolation.NON_INTEGER_NUMBER,
			ExtractionViolation.BLANK_STRING, ExtractionViolation.INVALID_UNICODE,
			ExtractionViolation.MISSING_EVIDENCE, ExtractionViolation.UNREADABLE);

	private static final Schema SCHEMA = loadSchema();

	@Test
	void schemaResourceIsContractDraft202012Schema() throws IOException {
		try (InputStream input = new ClassPathResource(ReceiptExtractionV1.SCHEMA_RESOURCE).getInputStream()) {
			JsonNode schema = MAPPER.readTree(input);
			assertThat(schema.get("$schema").stringValue()).isEqualTo("https://json-schema.org/draft/2020-12/schema");
			assertThat(schema.get("properties").get("schemaVersion").get("const").intValue()).isEqualTo(1);
			assertThat(schema.get("properties").get("lines").get("maxItems").intValue())
				.isEqualTo(ReceiptExtractionV1.MAX_LINES);
		}
	}

	@Test
	void agreesWithSchemaOnSchemaExpressibleCases() {
		for (Map.Entry<String, ExtractionViolation> sample : schemaExpressibleSamples().entrySet()) {
			ExtractionViolation violation = violationOf(sample.getKey());
			boolean schemaValid = SCHEMA.validate(MAPPER.readTree(sample.getKey())).isEmpty();

			assertThat(violation).as(sample.getKey()).isEqualTo(sample.getValue());
			assertThat(schemaValid).as(sample.getKey())
				.isEqualTo(violation == null || BEYOND_SCHEMA.contains(violation));
		}
	}

	@Test
	void rejectsSchemaValidInputsThatContractForbids() {
		Map<String, ExtractionViolation> samples = new LinkedHashMap<>();
		samples.put(json(document(line("quantity", 2.0))), ExtractionViolation.NON_INTEGER_NUMBER);
		samples.put("{\"schemaVersion\":1.0,\"coverage\":\"COMPLETE\",\"lines\":[" + json(line()) + "]}",
				ExtractionViolation.NON_INTEGER_NUMBER);
		samples.put(json(document(line("size", "   "))), ExtractionViolation.BLANK_STRING);
		samples.put(json(document(line("options", List.of("　")))), ExtractionViolation.BLANK_STRING);
		samples.put(json(document(line("rawText", "RAW"))).replace("\"RAW\"", "\"\\uD800\""),
				ExtractionViolation.INVALID_UNICODE);
		Map<String, Object> unsupported = emptyLine("ITEM");
		unsupported.put("quantity", 1);
		samples.put(json(document(unsupported)), ExtractionViolation.MISSING_EVIDENCE);
		samples.put("{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[]}", ExtractionViolation.UNREADABLE);

		for (Map.Entry<String, ExtractionViolation> sample : samples.entrySet()) {
			assertThat(SCHEMA.validate(MAPPER.readTree(sample.getKey()))).as(sample.getKey()).isEmpty();
			assertThat(violationOf(sample.getKey())).as(sample.getKey()).isEqualTo(sample.getValue());
		}
	}

	private static Map<String, ExtractionViolation> schemaExpressibleSamples() {
		Map<String, ExtractionViolation> samples = new LinkedHashMap<>();
		samples.put(json(document(line())), null);
		samples.put(json(document("PARTIAL", List.of(line(), emptyLine("UNREADABLE_REGION", "CROPPED_OR_BLURRED")))),
				null);
		samples.put(json(document(line("temperature", "HOT", "size", "L", "options", null, "quantity", 999))), null);
		samples.put(json(document("COMPLETE", Collections.nCopies(100, line()))), null);
		samples.put(json(document(line("options", Collections.nCopies(16, "a".repeat(100))))), null);
		samples.put("[]", ExtractionViolation.WRONG_TYPE);
		samples.put("{\"schemaVersion\":1,\"coverage\":\"COMPLETE\"}", ExtractionViolation.MISSING_FIELD);
		Map<String, Object> missingQuantity = line();
		missingQuantity.remove("quantity");
		samples.put(json(document(missingQuantity)), ExtractionViolation.MISSING_FIELD);
		samples.put(json(document(line("price", 1))), ExtractionViolation.UNKNOWN_FIELD);
		samples.put(json(document(line("quantity", "2"))), ExtractionViolation.WRONG_TYPE);
		samples.put(json(document(line("rawText", 1))), ExtractionViolation.WRONG_TYPE);
		samples.put(json(document(line("issues", null))), ExtractionViolation.WRONG_TYPE);
		samples.put(json(document(line("options", Collections.singletonList(null)))), ExtractionViolation.WRONG_TYPE);
		samples.put("{\"schemaVersion\":2,\"coverage\":\"COMPLETE\",\"lines\":[" + json(line()) + "]}",
				ExtractionViolation.UNSUPPORTED_VALUE);
		samples.put(json(document("DONE", List.of(line()))), ExtractionViolation.UNSUPPORTED_VALUE);
		samples.put(json(document(line("temperature", "WARM"))), ExtractionViolation.UNSUPPORTED_VALUE);
		samples.put(json(document(line("issues", List.of("PRICE")))), ExtractionViolation.UNSUPPORTED_VALUE);
		samples.put(json(document(line("quantity", 0))), ExtractionViolation.VALUE_OUT_OF_RANGE);
		samples.put(json(document(line("quantity", 1000))), ExtractionViolation.VALUE_OUT_OF_RANGE);
		samples.put(json(document(line("rawText", "a".repeat(501)))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		samples.put(json(document(line("size", "😀".repeat(161)))),
				ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		samples.put(json(document(line("normalizedMenuName", ""))), ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		samples.put(json(document(line("options", List.of("a".repeat(101))))),
				ExtractionViolation.STRING_LENGTH_OUT_OF_RANGE);
		samples.put(json(document("COMPLETE", Collections.nCopies(101, line()))), ExtractionViolation.TOO_MANY_ITEMS);
		samples.put(json(document(line("options", Collections.nCopies(17, "a")))), ExtractionViolation.TOO_MANY_ITEMS);
		samples.put(json(document(line("issues", List.of("SIZE_UNCLEAR", "SIZE_UNCLEAR")))),
				ExtractionViolation.DUPLICATE_ISSUE);
		samples.put(json(document("UNREADABLE", List.of(line()))), ExtractionViolation.COVERAGE_LINES_MISMATCH);
		samples.put(json(document("COMPLETE", List.of())), ExtractionViolation.COVERAGE_LINES_MISMATCH);
		samples.put(json(document("PARTIAL", List.of())), ExtractionViolation.COVERAGE_LINES_MISMATCH);
		return samples;
	}

	private static ExtractionViolation violationOf(String json) {
		return ExtractionJson.validate(json) instanceof Invalid invalid ? invalid.violation() : null;
	}

	private static Schema loadSchema() {
		try (InputStream input = new ClassPathResource(ReceiptExtractionV1.SCHEMA_RESOURCE).getInputStream()) {
			return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12)
				.getSchema(MAPPER.readTree(input));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
