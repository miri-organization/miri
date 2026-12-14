package com.miri.backend.receipt.analysis;

import static com.miri.backend.receipt.analysis.ExtractionJson.MAPPER;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.ClassPathResource;

import com.miri.backend.receipt.ReceiptAnalysisProperties;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Failure;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Success;
import com.miri.backend.receipt.analysis.AnthropicAnalyzerProperties.Effort;
import com.miri.backend.receipt.analysis.ExtractionValidationResult.Valid;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.JsonNode;

/**
 * Anthropic 분석기의 HTTP 스텁 계약 테스트(계약서 §6 테스트 계획 8-7). 실제 API를 부르지 않고 JDK HTTP 서버로
 * Messages API 응답을 흉내 낸다. 요청 형식, 결과·실패 정규화, 전송 증거, 재시도 없음, 로그 비노출을 확인한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class AnthropicReceiptImageAnalyzerTests {

	private static final String API_KEY = "sk-ant-test-stub-key-0000";

	private static final String MODEL = "claude-sonnet-5-5";

	private static final byte[] IMAGE = {(byte) 0x89, 'P', 'N', 'G', 1, 2, 3};

	private static final String CONTRACT_EXAMPLE = "{\"schemaVersion\":1,\"coverage\":\"COMPLETE\",\"lines\":[{\"kind\":\"ITEM\","
			+ "\"rawText\":\"ICE 카페 아메리카노 2\",\"rawItemName\":\"카페 아메리카노\",\"normalizedMenuName\":\"카페 아메리카노\","
			+ "\"temperature\":\"ICE\",\"size\":null,\"options\":[],\"quantity\":2,\"issues\":[]}]}";

	/** 공급자 오류 메시지. 로그나 결과에 나타나면 안 된다. */
	private static final String PROVIDER_MESSAGE = "provider-detail-should-not-leak";

	private HttpServer server;

	private final List<Recorded> requests = Collections.synchronizedList(new ArrayList<>());

	private volatile Responder responder = exchange -> respond(exchange, 200, message("end_turn", CONTRACT_EXAMPLE));

	private AnthropicReceiptImageAnalyzer analyzer;

	@BeforeEach
	void startStub() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			try (InputStream body = exchange.getRequestBody()) {
				requests.add(new Recorded(exchange.getRequestMethod(), exchange.getRequestURI().getPath(),
						exchange.getRequestHeaders().getFirst("x-api-key"),
						exchange.getRequestHeaders().getFirst("authorization"),
						exchange.getRequestHeaders().getFirst("anthropic-version"),
						new String(body.readAllBytes(), StandardCharsets.UTF_8)));
			}
			try {
				responder.respond(exchange);
			}
			catch (IOException ex) {
				// 클라이언트가 제한 시간으로 끊은 경우
			}
			finally {
				exchange.close();
			}
		});
		server.start();
		analyzer = analyzer(Duration.ofSeconds(5));
	}

	@AfterEach
	void stopStub() {
		analyzer.close();
		server.stop(0);
	}

	@Test
	void sendsImageWithStructuredOutputAndReturnsTheBodyUnvalidated() throws IOException {
		AnalysisOutcome outcome = analyzer.analyze(input("receipt-v1"));

		assertThat(outcome).isInstanceOf(Success.class);
		Success success = (Success) outcome;
		assertThat(success.deliveryEvidence()).isEqualTo(DeliveryEvidence.SENT);
		assertThat(new String(success.jsonUtf8(), StandardCharsets.UTF_8)).isEqualTo(CONTRACT_EXAMPLE);
		assertThat(ReceiptExtractionValidator.validate(success.jsonUtf8())).isInstanceOf(Valid.class);
		assertThat(analyzer.external()).isTrue();

		assertThat(requests).hasSize(1);
		Recorded request = requests.get(0);
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.path()).isEqualTo("/v1/messages");
		// SDK 버전에 따라 키를 x-api-key 또는 Authorization: Bearer로 보낸다. 설정한 키만 실려야 한다.
		assertThat(request.apiKey() != null ? request.apiKey() : request.authorization()).isIn(API_KEY,
				"Bearer " + API_KEY);
		assertThat(request.version()).isNotBlank();
		JsonNode body = MAPPER.readTree(request.body());
		assertThat(body.get("model").stringValue()).isEqualTo(MODEL);
		assertThat(body.get("max_tokens").longValue()).isEqualTo(16000);
		assertThat(body.has("thinking")).isFalse();
		assertThat(body.has("temperature")).isFalse();
		assertThat(body.get("system").toString()).contains("카페 영수증");
		JsonNode content = body.get("messages").get(0).get("content");
		assertThat(body.get("messages").get(0).get("role").stringValue()).isEqualTo("user");
		assertThat(content.get(0).get("type").stringValue()).isEqualTo("image");
		assertThat(content.get(0).get("source").get("type").stringValue()).isEqualTo("base64");
		assertThat(content.get(0).get("source").get("media_type").stringValue()).isEqualTo("image/png");
		assertThat(content.get(0).get("source").get("data").stringValue())
			.isEqualTo(Base64.getEncoder().encodeToString(IMAGE));
		assertThat(content.get(1).get("type").stringValue()).isEqualTo("text");
		JsonNode output = body.get("output_config");
		assertThat(output.get("effort").stringValue()).isEqualTo("low");
		assertThat(output.get("format").get("type").stringValue()).isEqualTo("json_schema");
		try (InputStream schema = new ClassPathResource(AnthropicReceiptImageAnalyzer.OUTPUT_SCHEMA_RESOURCE)
			.getInputStream()) {
			assertThat(output.get("format").get("schema")).isEqualTo(MAPPER.readTree(schema));
		}
	}

	@ParameterizedTest
	@CsvSource({"메가MGC커피 가천대역점, mega-mgc.md", "빽다방 성남가천대역점, paik-dabang.md",
			"스타벅스 가천대학교점, starbucks.md", "미지원 가천대점, ''"})
	void sendsOnlyCommonAndThePinnedCafeRules(String cafe, String file) throws IOException {
		String directory = "receipt/analysis/prompts/receipt-v4/";
		String expected = new ClassPathResource(directory + "common.md").getContentAsString(StandardCharsets.UTF_8).strip();
		if (!file.isEmpty()) {
			expected += "\n\n" + new ClassPathResource(directory + file).getContentAsString(StandardCharsets.UTF_8).strip();
		}
		try (var profiled = AnthropicReceiptImageAnalyzer.create(
				settings(Duration.ofSeconds(5), API_KEY, MODEL, Effort.LOW), worker("receipt-v4"))) {
			AnalysisOutcome outcome = profiled.analyze(input(ReceiptPrompts.forCafe("receipt-v4", cafe)));
			assertThat(outcome).isInstanceOf(Success.class);
			assertThat(ReceiptExtractionValidator.validate(((Success) outcome).jsonUtf8())).isInstanceOf(Valid.class);
		}
		assertThat(requests).hasSize(1);
		Recorded request = requests.getFirst();
		assertThat(request.path()).isEqualTo("/v1/messages");
		assertThat(request.method()).isEqualTo("POST");
		assertThat(request.body()).doesNotContain(cafe);
		JsonNode body = MAPPER.readTree(request.body());
		assertThat(body.get("system").stringValue()).isEqualTo(expected);
		assertThat(body.at("/messages/0/content/0/source/data").stringValue())
			.isEqualTo(Base64.getEncoder().encodeToString(IMAGE));
		assertThat(body.at("/output_config/format/type").stringValue()).isEqualTo("json_schema");
		try (InputStream schema = new ClassPathResource(AnthropicReceiptImageAnalyzer.OUTPUT_SCHEMA_RESOURCE)
				.getInputStream()) {
			assertThat(body.at("/output_config/format/schema")).isEqualTo(MAPPER.readTree(schema));
		}
	}

	@Test
	void omitsEffortWhenNotConfigured() {
		try (AnthropicReceiptImageAnalyzer noEffort = AnthropicReceiptImageAnalyzer.create(
				settings(Duration.ofSeconds(5), API_KEY, MODEL, null), worker("receipt-v1"))) {
			noEffort.analyze(input("receipt-v1"));
		}
		JsonNode output = MAPPER.readTree(requests.get(0).body()).get("output_config");
		assertThat(output.has("effort")).isFalse();
		assertThat(output.get("format").get("type").stringValue()).isEqualTo("json_schema");
	}

	@Test
	void structurallyInvalidBodyIsStillReturnedForTheValidator() {
		responder = exchange -> respond(exchange, 200, message("end_turn", "{\"schemaVersion\":1}"));

		AnalysisOutcome outcome = analyzer.analyze(input("receipt-v1"));

		assertThat(outcome).isInstanceOf(Success.class);
		assertThat(ReceiptExtractionValidator.validate(((Success) outcome).jsonUtf8()))
			.isInstanceOf(ExtractionValidationResult.Invalid.class);
	}

	@Test
	void refusalIsProviderRefused() {
		responder = exchange -> respond(exchange, 200, message("refusal", "I can't help with that."));

		assertThat(analyzer.analyze(input("receipt-v1")))
			.isEqualTo(new Failure(AnalysisFailureCode.PROVIDER_REFUSED, DeliveryEvidence.SENT));
	}

	@Test
	void truncatedOrUnexpectedStopIsInvalidResponse() {
		for (String stop : new String[] {"max_tokens", "pause_turn", "tool_use"}) {
			responder = exchange -> respond(exchange, 200, message(stop, CONTRACT_EXAMPLE));
			assertThat(analyzer.analyze(input("receipt-v1"))).as(stop)
				.isEqualTo(new Failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT));
		}
	}

	@Test
	void emptyOversizedOrMalformedResponseIsInvalidResponse() {
		responder = exchange -> respond(exchange, 200, messageWithoutText("end_turn"));
		assertThat(analyzer.analyze(input("receipt-v1")))
			.isEqualTo(new Failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT));

		String oversized = "{\"schemaVersion\":1,\"pad\":\"" + "a".repeat(ReceiptExtractionParser.MAX_RESPONSE_BYTES) + "\"}";
		responder = exchange -> respond(exchange, 200, message("end_turn", oversized));
		assertThat(analyzer.analyze(input("receipt-v1")))
			.isEqualTo(new Failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT));

		responder = exchange -> respond(exchange, 200, "not json at all");
		assertThat(analyzer.analyze(input("receipt-v1")))
			.isEqualTo(new Failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT));
	}

	@ParameterizedTest
	@CsvSource({"400, invalid_request_error, PROVIDER_REFUSED", "401, authentication_error, PROVIDER_REFUSED",
			"403, permission_error, PROVIDER_REFUSED", "404, not_found_error, PROVIDER_REFUSED",
			"413, request_too_large, PROVIDER_REFUSED", "408, timeout_error, TIMEOUT",
			"429, rate_limit_error, PROVIDER_UNAVAILABLE", "500, api_error, PROVIDER_UNAVAILABLE",
			"503, api_error, PROVIDER_UNAVAILABLE", "504, timeout_error, TIMEOUT",
			"529, overloaded_error, PROVIDER_UNAVAILABLE"})
	void errorStatusesAreNormalizedAsSentWithoutRetry(int status, String type, AnalysisFailureCode expected,
			CapturedOutput output) {
		responder = exchange -> {
			exchange.getResponseHeaders().add("request-id", "req_stub_" + status);
			exchange.getResponseHeaders().add("x-should-retry", "true");
			respond(exchange, status, "{\"type\":\"error\",\"error\":{\"type\":\"" + type + "\",\"message\":\""
					+ PROVIDER_MESSAGE + "\"},\"request_id\":\"req_stub_" + status + "\"}");
		};

		assertThat(analyzer.analyze(input("receipt-v1"))).isEqualTo(new Failure(expected, DeliveryEvidence.SENT));
		assertThat(requests).as("SDK 자동 재시도 없음").hasSize(1);
		assertThat(output).contains(expected.name()).contains(String.valueOf(status)).doesNotContain(PROVIDER_MESSAGE);
	}

	@Test
	void responseTimeoutIsUncertainTimeout() {
		responder = exchange -> {
			try {
				Thread.sleep(3_000);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			respond(exchange, 200, message("end_turn", CONTRACT_EXAMPLE));
		};
		try (AnthropicReceiptImageAnalyzer fast = analyzer(Duration.ofMillis(300))) {
			assertThat(fast.analyze(input("receipt-v1")))
				.isEqualTo(new Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.UNCERTAIN));
		}
		assertThat(requests).hasSize(1);
	}

	/**
	 * SDK 재시도를 꺼도 OkHttp는 503 + {@code Retry-After: 0}을 한 번 더 보내고, 3xx는 Location으로 따라간다. 논리적 호출
	 * 1회에 실제 HTTP 요청은 최대 1회여야 하므로 어떤 응답에서도 두 번째 요청이 나가면 안 된다.
	 */
	@ParameterizedTest
	@CsvSource({"503, Retry-After, 0, PROVIDER_UNAVAILABLE", "408, Retry-After, 0, TIMEOUT",
			"301, Location, /v1/messages, PROVIDER_UNAVAILABLE", "302, Location, /v1/messages, PROVIDER_UNAVAILABLE",
			"303, Location, /v1/messages, PROVIDER_UNAVAILABLE", "307, Location, /v1/messages, PROVIDER_UNAVAILABLE",
			"308, Location, /v1/messages, PROVIDER_UNAVAILABLE"})
	void transportLevelResendsAreBlocked(int status, String header, String value, AnalysisFailureCode expected) {
		responder = exchange -> {
			exchange.getResponseHeaders().add(header, value);
			respond(exchange, status, "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\""
					+ PROVIDER_MESSAGE + "\"}}");
		};

		assertThat(analyzer.analyze(input("receipt-v1"))).isEqualTo(new Failure(expected, DeliveryEvidence.SENT));
		assertThat(requests).as("논리적 호출 1회당 HTTP 요청 1회").hasSize(1);
	}

	@Test
	void retryAfterZeroIsNotResentEvenWhenTheSecondAttemptWouldSucceed() {
		responder = exchange -> {
			if (requests.size() == 1) {
				exchange.getResponseHeaders().add("Retry-After", "0");
				respond(exchange, 503, "{\"type\":\"error\",\"error\":{\"type\":\"api_error\",\"message\":\"busy\"}}");
				return;
			}
			respond(exchange, 200, message("end_turn", CONTRACT_EXAMPLE));
		};

		assertThat(analyzer.analyze(input("receipt-v1")))
			.isEqualTo(new Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.SENT));
		assertThat(requests).hasSize(1);
	}

	@Test
	void bodyReadTimeoutAfterHeadersIsSentTimeout() {
		responder = exchange -> {
			byte[] bytes = message("end_turn", CONTRACT_EXAMPLE).getBytes(StandardCharsets.UTF_8);
			exchange.getResponseHeaders().add("content-type", "application/json");
			exchange.sendResponseHeaders(200, bytes.length);
			exchange.getResponseBody().write(bytes, 0, bytes.length / 2);
			exchange.getResponseBody().flush();
			try {
				Thread.sleep(3_000);
			}
			catch (InterruptedException ex) {
				Thread.currentThread().interrupt();
			}
			exchange.getResponseBody().write(bytes, bytes.length / 2, bytes.length - bytes.length / 2);
		};
		try (AnthropicReceiptImageAnalyzer fast = analyzer(Duration.ofMillis(300))) {
			assertThat(fast.analyze(input("receipt-v1")))
				.isEqualTo(new Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.SENT));
		}
		assertThat(requests).hasSize(1);
	}

	@Test
	void refusedConnectionIsNotSent() throws IOException {
		int closedPort;
		try (ServerSocket socket = new ServerSocket(0)) {
			closedPort = socket.getLocalPort();
		}
		AnthropicAnalyzerProperties unreachable = new AnthropicAnalyzerProperties(API_KEY, MODEL,
				URI.create("http://127.0.0.1:" + closedPort), Duration.ofSeconds(5), 16000, Effort.LOW);
		try (AnthropicReceiptImageAnalyzer offline = AnthropicReceiptImageAnalyzer.create(unreachable,
				worker("receipt-v1"))) {
			assertThat(offline.analyze(input("receipt-v1")))
				.isEqualTo(new Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT));
		}
	}

	@Test
	void unknownPromptVersionIsNotSent() {
		for (String version : new String[] {"receipt-v9", "../secret", "Receipt-V1", "receipt-v4-mega"}) {
			assertThat(analyzer.analyze(input(version))).as(version)
				.isEqualTo(new Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT));
		}
		assertThat(requests).isEmpty();
	}

	@Test
	void logsNeverContainKeyImagePromptOrBodies(CapturedOutput output) {
		String marker = "원문표식-영수증-본문";
		responder = exchange -> respond(exchange, 200, message("max_tokens", "{\"rawText\":\"" + marker + "\"}"));
		analyzer.analyze(input("receipt-v1"));
		responder = exchange -> respond(exchange, 400,
				"{\"type\":\"error\",\"error\":{\"type\":\"invalid_request_error\",\"message\":\"" + PROVIDER_MESSAGE
						+ " " + API_KEY + "\"}}");
		analyzer.analyze(input("receipt-v1"));

		assertThat(output).contains("INVALID_RESPONSE").contains("PROVIDER_REFUSED");
		assertThat(output).doesNotContain(API_KEY)
			.doesNotContain(marker)
			.doesNotContain(PROVIDER_MESSAGE)
			.doesNotContain(Base64.getEncoder().encodeToString(IMAGE))
			.doesNotContain("카페 영수증 사진");
	}

	@Test
	void createRejectsIncompleteSettings() {
		assertThatThrownBy(() -> AnthropicReceiptImageAnalyzer.create(settings(Duration.ofSeconds(5), null, MODEL,
				Effort.LOW), worker("receipt-v1")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageNotContaining(MODEL);
		assertThatThrownBy(() -> AnthropicReceiptImageAnalyzer.create(settings(Duration.ofSeconds(5), API_KEY, " ",
				Effort.LOW), worker("receipt-v1")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageNotContaining(API_KEY);
		assertThatThrownBy(() -> AnthropicReceiptImageAnalyzer.create(settings(Duration.ofSeconds(60), API_KEY, MODEL,
				Effort.LOW), worker("receipt-v1")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("lease");
		assertThatThrownBy(() -> AnthropicReceiptImageAnalyzer.create(settings(Duration.ofSeconds(5), API_KEY, MODEL,
				Effort.LOW), worker("receipt-v9")))
			.isInstanceOf(IllegalStateException.class)
			.hasMessageContaining("prompt");
		assertThatThrownBy(() -> new AnthropicAnalyzerProperties(API_KEY, MODEL, null, Duration.ZERO, 16000, null))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new AnthropicAnalyzerProperties(API_KEY, MODEL, null, Duration.ofSeconds(5),
				AnthropicAnalyzerProperties.MAX_TOKENS_LIMIT + 1, null))
			.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void settingsToStringMasksTheApiKey() {
		assertThat(settings(Duration.ofSeconds(5), API_KEY, MODEL, Effort.LOW).toString()).doesNotContain(API_KEY)
			.contains("apiKey=***")
			.contains(MODEL);
		assertThat(settings(Duration.ofSeconds(5), null, MODEL, Effort.LOW).toString()).contains("apiKey=unset");
	}

	private AnthropicReceiptImageAnalyzer analyzer(Duration timeout) {
		return AnthropicReceiptImageAnalyzer.create(settings(timeout, API_KEY, MODEL, Effort.LOW), worker("receipt-v1"));
	}

	private AnthropicAnalyzerProperties settings(Duration timeout, String apiKey, String model, Effort effort) {
		return new AnthropicAnalyzerProperties(apiKey, model, URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
				timeout, 16000, effort);
	}

	private static ReceiptAnalysisProperties worker(String promptVersion) {
		return new ReceiptAnalysisProperties(2, Duration.ofSeconds(60), Duration.ofMinutes(5), 50, promptVersion,
				"matcher-v1");
	}

	private static ReceiptImageInput input(String promptVersion) {
		return new ReceiptImageInput(IMAGE, "image/png", ReceiptExtractionV1.SCHEMA_VERSION, promptVersion);
	}

	private static String message(String stopReason, String text) {
		return MAPPER.writeValueAsString(Map.of("id", "msg_stub", "type", "message", "role", "assistant", "model", MODEL,
				"content", List.of(Map.of("type", "text", "text", text)), "stop_reason", stopReason, "usage",
				Map.of("input_tokens", 10, "output_tokens", 10)));
	}

	private static String messageWithoutText(String stopReason) {
		return MAPPER.writeValueAsString(Map.of("id", "msg_stub", "type", "message", "role", "assistant", "model", MODEL,
				"content", List.of(), "stop_reason", stopReason, "usage", Map.of("input_tokens", 10, "output_tokens", 0)));
	}

	private static void respond(HttpExchange exchange, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		exchange.getResponseHeaders().add("content-type", "application/json");
		exchange.sendResponseHeaders(status, bytes.length);
		exchange.getResponseBody().write(bytes);
	}

	@FunctionalInterface
	private interface Responder {

		void respond(HttpExchange exchange) throws IOException;

	}

	private record Recorded(String method, String path, String apiKey, String authorization, String version,
			String body) {
	}

}
