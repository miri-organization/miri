package com.miri.backend.receipt.analysis;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.core.io.ClassPathResource;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.JsonValue;
import com.anthropic.core.RequestOptions;
import com.anthropic.core.http.HttpClient;
import com.anthropic.core.http.HttpRequest;
import com.anthropic.core.http.HttpRequestBody;
import com.anthropic.core.http.HttpResponse;
import com.anthropic.errors.AnthropicInvalidDataException;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.GatewayTimeoutException;
import com.anthropic.errors.RequestTimeoutException;
import com.anthropic.models.messages.Base64ImageSource;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.ImageBlockParam;
import com.anthropic.models.messages.JsonOutputFormat;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.models.messages.TextBlockParam;
import com.miri.backend.receipt.ReceiptAnalysisProperties;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Failure;
import com.miri.backend.receipt.analysis.AnalysisOutcome.Success;
import com.miri.backend.receipt.analysis.AnthropicAnalyzerProperties.Effort;

import lombok.extern.slf4j.Slf4j;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * Anthropic Claude Messages API로 영수증 이미지를 분석하는 외부 분석기(Task 8-7, 계약서 §3).
 *
 * <p>공식 Java SDK로 이미지(base64)와 지시문을 보내고 구조화 출력({@code output_config.format})으로 JSON을 받는다.
 * 공급자 스키마({@link #OUTPUT_SCHEMA_RESOURCE})는 계약 스키마에서 API가 지원하지 않는 길이·범위·개수·조건 제약을
 * 뺀 것이다. 따라서 응답은 검증하지 않고 {@link Success}로 돌려주고, 계약 전체 검증은 Worker가
 * {@link ReceiptExtractionValidator}로 한다.
 *
 * <p>재시도는 Worker 책임이므로 SDK 자동 재시도를 끄고, OkHttp의 후속 요청(503 {@code Retry-After: 0}, 리다이렉트
 * 등)도 {@link SingleAttemptHttpClient}로 막는다. 한 시도에서 여러 번 전송되면 호출 회계가 어긋나기 때문이다. 실패는 공급자 메시지·응답 원문 없이 내부 실패 코드와 전송 증거로만 정규화한다.
 *
 * <ul>
 * <li>응답을 받음: {@code SENT}. 거부({@code stop_reason=refusal})와 4xx는 {@code PROVIDER_REFUSED}, 408·504는
 * {@code TIMEOUT}, 429·5xx는 {@code PROVIDER_UNAVAILABLE}, 잘림·형식 이상은 {@code INVALID_RESPONSE}다. 헤더를 받은 뒤
 * 본문을 읽다 제한 시간을 넘기면 {@code TIMEOUT}이다.</li>
 * <li>연결 거부·주소 해석 실패: 요청이 나가지 않았으므로 {@code NOT_SENT}, {@code PROVIDER_UNAVAILABLE}.</li>
 * <li>응답 대기 중 제한 시간 초과·그 밖의 입출력 오류: 전송 여부를 확정할 수 없으므로 {@code UNCERTAIN}.</li>
 * </ul>
 *
 * <p>로그에는 실패 코드, 전송 증거, HTTP 상태, 예외 유형, 공급자 요청 ID만 남긴다. API 키, 이미지, 지시문, 응답
 * 본문, 공급자 오류 메시지는 남기지 않는다. 상태가 없으므로 여러 Worker 스레드에서 동시에 호출할 수 있다.
 */
@Slf4j
public final class AnthropicReceiptImageAnalyzer implements ReceiptImageAnalyzer, AutoCloseable {

	static final String OUTPUT_SCHEMA_RESOURCE = "receipt/analysis/anthropic/receipt-extraction-v1.output-schema.json";

	static final String PROMPT_RESOURCE_PATTERN = "receipt/analysis/prompts/%s.txt";

	static final String USER_INSTRUCTION = "첨부한 영수증 이미지의 주문 품목 줄을 지시에 따라 추출하라.";

	/** 리소스 경로에 넣어도 안전한 지시문 버전. */
	private static final Pattern PROMPT_VERSION = Pattern.compile("[a-z0-9][a-z0-9.-]{0,31}");

	private final AnthropicClient client;

	private final String model;

	private final long maxTokens;

	private final @Nullable Effort effort;

	private final JsonOutputFormat outputFormat;

	private final Map<String, Optional<String>> prompts = new ConcurrentHashMap<>();

	AnthropicReceiptImageAnalyzer(AnthropicClient client, String model, long maxTokens, @Nullable Effort effort) {
		this.client = client;
		this.model = model;
		this.maxTokens = maxTokens;
		this.effort = effort;
		this.outputFormat = JsonOutputFormat.builder().schema(loadOutputSchema()).build();
	}

	/**
	 * 설정을 검사하고 분석기를 만든다. 모델명·API 키가 없거나, 호출 제한이 Worker 실행 만료 이상이거나, 접수에 고정할
	 * 지시문 버전의 지시문이 없으면 기동을 막는다.
	 */
	public static AnthropicReceiptImageAnalyzer create(AnthropicAnalyzerProperties settings,
			ReceiptAnalysisProperties worker) {
		if (!AnthropicAnalyzerProperties.hasText(settings.apiKey())
				|| !AnthropicAnalyzerProperties.hasText(settings.model())) {
			throw new IllegalStateException(
					"miri.receipt.analysis.anthropic.api-key and model are required for the anthropic analyzer");
		}
		if (settings.timeout().compareTo(worker.lease()) >= 0) {
			throw new IllegalStateException("Anthropic analyzer timeout must be shorter than the worker lease");
		}
		AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder()
			.apiKey(settings.apiKey())
			.timeout(settings.timeout())
			.maxRetries(0)
			.addInterceptor(SingleAttemptHttpClient::new);
		if (settings.baseUrl() != null) {
			builder.baseUrl(settings.baseUrl().toString());
		}
		AnthropicReceiptImageAnalyzer analyzer = new AnthropicReceiptImageAnalyzer(builder.build(),
				settings.model().strip(), settings.maxTokens(), settings.effort());
		if (analyzer.prompt(worker.promptVersion()).isEmpty()) {
			analyzer.close();
			throw new IllegalStateException("No receipt analysis prompt for the configured prompt version");
		}
		return analyzer;
	}

	@Override
	public AnalysisOutcome analyze(ReceiptImageInput input) {
		Optional<String> prompt = prompt(input.promptVersion());
		if (prompt.isEmpty()) {
			return failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT, null, "MissingPrompt");
		}
		MessageCreateParams params = request(input, prompt.get());
		Message message;
		try {
			message = client.messages().create(params);
		}
		catch (RequestTimeoutException | GatewayTimeoutException ex) {
			return failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.SENT, ex);
		}
		catch (AnthropicServiceException ex) {
			int status = ex.statusCode();
			AnalysisFailureCode code = status >= 400 && status < 500 && status != 429
					? AnalysisFailureCode.PROVIDER_REFUSED : AnalysisFailureCode.PROVIDER_UNAVAILABLE;
			return failure(code, DeliveryEvidence.SENT, ex);
		}
		catch (AnthropicIoException ex) {
			if (causedBy(ex, ConnectException.class, UnknownHostException.class, NoRouteToHostException.class)) {
				return failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT, ex);
			}
			AnalysisFailureCode code = causedBy(ex, InterruptedIOException.class) ? AnalysisFailureCode.TIMEOUT
					: AnalysisFailureCode.PROVIDER_UNAVAILABLE;
			return failure(code, DeliveryEvidence.UNCERTAIN, ex);
		}
		catch (AnthropicInvalidDataException ex) {
			return failure(afterHeadersFailure(ex), DeliveryEvidence.SENT, ex);
		}
		catch (RuntimeException ex) {
			return failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.UNCERTAIN, ex);
		}
		try {
			return read(message);
		}
		catch (RuntimeException ex) {
			// SDK는 응답 필드를 처음 읽을 때 형식을 검사한다.
			return failure(afterHeadersFailure(ex), DeliveryEvidence.SENT, ex);
		}
	}

	/**
	 * 응답 헤더를 받은 뒤 본문 처리 중 난 오류의 코드. 본문을 읽다 제한 시간을 넘긴 것(SDK가 읽기 오류로 감싼
	 * {@link InterruptedIOException})은 형식 오류가 아니라 {@code TIMEOUT}이고, 나머지는 {@code INVALID_RESPONSE}다. 응답
	 * 헤더를 받았으므로 둘 다 {@code SENT}다.
	 */
	private static AnalysisFailureCode afterHeadersFailure(RuntimeException ex) {
		return causedBy(ex, InterruptedIOException.class) ? AnalysisFailureCode.TIMEOUT
				: AnalysisFailureCode.INVALID_RESPONSE;
	}

	@Override
	public void close() {
		client.close();
	}

	String model() {
		return model;
	}

	MessageCreateParams request(ReceiptImageInput input, String prompt) {
		ImageBlockParam image = ImageBlockParam.builder()
			.source(Base64ImageSource.builder()
				.data(Base64.getEncoder().encodeToString(input.imageBytes()))
				.mediaType(Base64ImageSource.MediaType.of(input.mediaType()))
				.build())
			.build();
		OutputConfig.Builder output = OutputConfig.builder().format(outputFormat);
		if (effort != null) {
			output.effort(OutputConfig.Effort.of(effort.name().toLowerCase(Locale.ROOT)));
		}
		return MessageCreateParams.builder()
			.model(model)
			.maxTokens(maxTokens)
			.system(prompt)
			.outputConfig(output.build())
			.addUserMessageOfContentBlockParams(List.of(ContentBlockParam.ofImage(image),
					ContentBlockParam.ofText(TextBlockParam.builder().text(USER_INSTRUCTION).build())))
			.build();
	}

	private AnalysisOutcome read(Message message) {
		StopReason reason = message.stopReason().orElse(null);
		if (StopReason.REFUSAL.equals(reason)) {
			return failure(AnalysisFailureCode.PROVIDER_REFUSED, DeliveryEvidence.SENT, null, "Refusal");
		}
		if (!StopReason.END_TURN.equals(reason)) {
			// max_tokens 잘림 등. 스키마를 지키지 않았을 수 있으므로 본문을 쓰지 않는다.
			return failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT, null,
					"StopReason:" + (reason == null ? "none" : reason.asString()));
		}
		String text = message.content()
			.stream()
			.flatMap(block -> block.text().stream())
			.map(TextBlock::text)
			.collect(Collectors.joining());
		byte[] json = text.getBytes(StandardCharsets.UTF_8);
		if (json.length == 0 || json.length > ReceiptExtractionParser.MAX_RESPONSE_BYTES) {
			return failure(AnalysisFailureCode.INVALID_RESPONSE, DeliveryEvidence.SENT, null, "ResponseSize");
		}
		return new Success(json, DeliveryEvidence.SENT);
	}

	Optional<String> prompt(String version) {
		return prompts.computeIfAbsent(version, AnthropicReceiptImageAnalyzer::loadPrompt);
	}

	private static Optional<String> loadPrompt(String version) {
		if (!PROMPT_VERSION.matcher(version).matches()) {
			return Optional.empty();
		}
		ClassPathResource resource = new ClassPathResource(PROMPT_RESOURCE_PATTERN.formatted(version));
		if (!resource.exists()) {
			return Optional.empty();
		}
		try (InputStream in = resource.getInputStream()) {
			String text = new String(in.readAllBytes(), StandardCharsets.UTF_8).strip();
			return text.isEmpty() ? Optional.empty() : Optional.of(text);
		}
		catch (IOException ex) {
			return Optional.empty();
		}
	}

	private static JsonOutputFormat.Schema loadOutputSchema() {
		try (InputStream in = new ClassPathResource(OUTPUT_SCHEMA_RESOURCE).getInputStream()) {
			Map<String, Object> schema = JsonMapper.builder().build().readValue(in, new TypeReference<>() {
			});
			Map<String, JsonValue> properties = new LinkedHashMap<>();
			schema.forEach((key, value) -> properties.put(key, JsonValue.from(value)));
			return JsonOutputFormat.Schema.builder().additionalProperties(properties).build();
		}
		catch (IOException ex) {
			throw new IllegalStateException("Cannot load the receipt output schema", ex);
		}
	}

	@SafeVarargs
	private static boolean causedBy(Throwable ex, Class<? extends Throwable>... types) {
		for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
			for (Class<? extends Throwable> type : types) {
				if (type.isInstance(cause)) {
					return true;
				}
			}
			if (cause.getCause() == cause) {
				break;
			}
		}
		return false;
	}

	/**
	 * 논리적 호출 1회에 HTTP 요청이 최대 1회만 나가도록 전송 계층의 자동 재전송을 막는다.
	 *
	 * <p>SDK 재시도({@code maxRetries(0)})와 연결 실패 재시도(SDK가 OkHttp {@code retryOnConnectionFailure=false}로
	 * 고정)는 이미 꺼져 있다. 그래도 OkHttp는 503 + {@code Retry-After: 0}, 421(HTTP/2 연결 병합), 3xx 리다이렉트에서
	 * 후속 요청을 보낸다. 본문을 1회용으로 표시하면 OkHttp는 본문이 있는 후속 요청(503·421·307·308)을 보내지 않고
	 * 받은 응답을 그대로 돌려준다. 본문 없이 GET으로 바꿔 보내는 301·302·303은 리다이렉트 추적을 꺼서 막는다.
	 */
	private static final class SingleAttemptHttpClient implements HttpClient {

		private final HttpClient delegate;

		SingleAttemptHttpClient(HttpClient delegate) {
			this.delegate = delegate;
		}

		@Override
		public HttpResponse execute(HttpRequest request, RequestOptions options) {
			return delegate.execute(oneShot(request), withoutRedirects(options));
		}

		@Override
		public CompletableFuture<HttpResponse> executeAsync(HttpRequest request, RequestOptions options) {
			return delegate.executeAsync(oneShot(request), withoutRedirects(options));
		}

		@Override
		public void close() {
			delegate.close();
		}

		private static HttpRequest oneShot(HttpRequest request) {
			return request.body()
				.<HttpRequest>map(body -> request.toBuilder().body(new OneShotBody(body)).build())
				.orElse(request);
		}

		private static RequestOptions withoutRedirects(RequestOptions options) {
			return options.toBuilder().followRedirects(false).build();
		}

	}

	/** OkHttp에 {@code isOneShot()=true}로 전달되는 본문. 내용은 그대로 위임한다. */
	private record OneShotBody(HttpRequestBody delegate) implements HttpRequestBody {

		@Override
		public void writeTo(OutputStream out) {
			delegate.writeTo(out);
		}

		@Override
		public @Nullable String contentType() {
			return delegate.contentType();
		}

		@Override
		public long contentLength() {
			return delegate.contentLength();
		}

		@Override
		public boolean repeatable() {
			return false;
		}

		@Override
		public <T> T json(Class<T> type) {
			return delegate.json(type);
		}

		@Override
		public void close() {
			delegate.close();
		}

	}

	private static Failure failure(AnalysisFailureCode code, DeliveryEvidence evidence, RuntimeException ex) {
		return failure(code, evidence, ex, ex.getClass().getSimpleName());
	}

	private static Failure failure(AnalysisFailureCode code, DeliveryEvidence evidence, @Nullable RuntimeException ex,
			String cause) {
		String status = ex instanceof AnthropicServiceException service ? String.valueOf(service.statusCode()) : "-";
		String requestId = ex instanceof AnthropicServiceException service ? service.requestId().orElse("-") : "-";
		log.warn("영수증 분석 공급자 호출 실패. 코드: {}, 전송: {}, 상태: {}, 원인 유형: {}, 요청 ID: {}", code, evidence, status,
				cause, requestId);
		return new Failure(code, evidence);
	}
}
