package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.MAPPER;
import static com.miri.backend.receipt.analysis.ExtractionJson.document;
import static com.miri.backend.receipt.analysis.ExtractionJson.emptyLine;
import static com.miri.backend.receipt.analysis.ExtractionJson.json;
import static com.miri.backend.receipt.analysis.ExtractionJson.line;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import tools.jackson.databind.JsonNode;

/**
 * 공급자 출력 스키마가 Anthropic 구조화 출력이 지원하는 키워드만 쓰고, 계약 스키마보다 넓기만 한지 확인한다. 넓어진
 * 부분(길이·범위·개수·조건)은 {@link ReceiptExtractionValidator}가 막는다.
 */
class AnthropicOutputSchemaTests {

	/** 구조화 출력이 지원하지 않는 키워드(공식 문서 Structured outputs의 JSON Schema 제한). */
	private static final Set<String> UNSUPPORTED = Set.of("minLength", "maxLength", "minimum", "maximum",
			"exclusiveMinimum", "exclusiveMaximum", "multipleOf", "maxItems", "uniqueItems", "if", "then", "else",
			"oneOf", "not", "pattern", "$schema", "minProperties", "maxProperties");

	private static final JsonNode PROVIDER = read(AnthropicReceiptImageAnalyzer.OUTPUT_SCHEMA_RESOURCE);

	private static final JsonNode CONTRACT = read(ReceiptExtractionV1.SCHEMA_RESOURCE);

	@Test
	void usesOnlySupportedKeywordsAndClosesEveryObject() {
		List<String> problems = new ArrayList<>();
		inspect(PROVIDER, "$", problems);
		assertThat(problems).isEmpty();
	}

	@Test
	void keepsTheContractFieldsAndEnums() {
		assertThat(PROVIDER.get("required")).isEqualTo(CONTRACT.get("required"));
		assertThat(PROVIDER.get("properties").get("coverage").get("enum"))
			.isEqualTo(CONTRACT.get("properties").get("coverage").get("enum"));
		JsonNode providerLine = PROVIDER.get("$defs").get("line");
		JsonNode contractLine = CONTRACT.get("$defs").get("line");
		assertThat(providerLine.get("required")).isEqualTo(contractLine.get("required"));
		for (String field : List.of("kind", "temperature")) {
			assertThat(providerLine.get("properties").get(field).get("enum")).as(field)
				.isEqualTo(contractLine.get("properties").get(field).get("enum"));
		}
		assertThat(providerLine.get("properties").get("issues").get("items").get("enum"))
			.isEqualTo(contractLine.get("properties").get("issues").get("items").get("enum"));
	}

	@Test
	void acceptsEveryContractValidDocument() {
		Schema provider = schema(PROVIDER);
		Schema contract = schema(CONTRACT);
		List<String> samples = List.of(json(document(line())),
				json(document("PARTIAL", List.of(line(), emptyLine("UNREADABLE_REGION", "CROPPED_OR_BLURRED")))),
				json(document(line("temperature", "HOT", "size", "L", "options", null, "quantity", 999))),
				json(document("COMPLETE", Collections.nCopies(100, line()))),
				json(document(line("options", Collections.nCopies(16, "a".repeat(100))))),
				json(document(line("rawText", null, "rawItemName", null, "normalizedMenuName", null, "temperature", null,
						"options", null, "quantity", null, "issues", List.of("NAME_UNCLEAR")))),
				"{\"schemaVersion\":1,\"coverage\":\"UNREADABLE\",\"lines\":[]}");
		for (String sample : samples) {
			JsonNode node = MAPPER.readTree(sample);
			assertThat(contract.validate(node)).as(sample).isEmpty();
			assertThat(provider.validate(node)).as(sample).isEmpty();
		}
	}

	@Test
	void stillRejectsUnknownFieldsAndValues() {
		Schema provider = schema(PROVIDER);
		for (String sample : List.of(json(document(line("price", 1))), json(document(line("temperature", "WARM"))),
				json(document(line("quantity", "2"))), json(document("DONE", List.of(line()))),
				"{\"schemaVersion\":2,\"coverage\":\"COMPLETE\",\"lines\":[]}")) {
			assertThat(provider.validate(MAPPER.readTree(sample))).as(sample).isNotEmpty();
		}
	}

	private static void inspect(JsonNode node, String path, List<String> problems) {
		if (node.isArray()) {
			for (int i = 0; i < node.size(); i++) {
				inspect(node.get(i), path + "[" + i + "]", problems);
			}
			return;
		}
		if (!node.isObject()) {
			return;
		}
		for (Map.Entry<String, JsonNode> field : node.properties()) {
			String key = field.getKey();
			boolean inPropertyNames = path.endsWith(".properties") || path.endsWith(".$defs");
			if (!inPropertyNames && UNSUPPORTED.contains(key)) {
				problems.add(path + "." + key);
			}
			if (!inPropertyNames && key.equals("minItems") && field.getValue().intValue() > 1) {
				problems.add(path + ".minItems>1");
			}
			inspect(field.getValue(), path + "." + key, problems);
		}
		boolean isObjectSchema = node.has("type") && node.get("type").isString()
				&& node.get("type").stringValue().equals("object");
		if (isObjectSchema && !(node.has("additionalProperties") && node.get("additionalProperties").isBoolean()
				&& !node.get("additionalProperties").booleanValue())) {
			problems.add(path + " additionalProperties");
		}
		if (node.has("anyOf") && (node.has("type") || node.has("properties"))) {
			problems.add(path + " anyOf with type");
		}
	}

	private static Schema schema(JsonNode node) {
		return SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12).getSchema(node);
	}

	private static JsonNode read(String resource) {
		try (InputStream input = new ClassPathResource(resource).getInputStream()) {
			return MAPPER.readTree(input);
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
