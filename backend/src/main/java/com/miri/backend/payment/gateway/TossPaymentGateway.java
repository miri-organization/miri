package com.miri.backend.payment.gateway;

import java.io.IOException;
import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.miri.backend.payment.PaymentProperties;
import com.miri.backend.payment.domain.PaymentProvider;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 토스페이먼츠 테스트 API(결제 승인·조회). 계약은 설계서 2.2, PoC 결과는 19장.
 *
 * <p>테스트 시크릿 키({@code test_sk_})만 받는다. 라이브 키나 빈 키면 애플리케이션이 시작되지 않는다. 키는 인증 헤더로만 쓰고
 * 로그·예외 메시지에 남기지 않는다. 응답은 HTTP 상태와 오류 코드로 확정 실패와 결과 미확정을 나눈다.
 */
public class TossPaymentGateway implements PaymentGateway {

	private static final Logger log = LoggerFactory.getLogger(TossPaymentGateway.class);

	private static final String TEST_SECRET_KEY_PREFIX = "test_sk_";

	/** 결과를 알 수 없어 조회나 같은 멱등키 재요청으로 확정해야 하는 오류 코드. */
	private static final Set<String> UNKNOWN_CODES = Set.of("IDEMPOTENT_REQUEST_PROCESSING", "PROVIDER_ERROR",
			"FAILED_INTERNAL_SYSTEM_PROCESSING", "FAILED_PAYMENT_INTERNAL_SYSTEM_PROCESSING", "UNKNOWN_PAYMENT_ERROR",
			// 키 설정 오류는 PG가 처리하지 않았지만, 운영 설정을 고친 뒤 재동기화로 정리하도록 미확정으로 둔다.
			"UNAUTHORIZED_KEY", "INCORRECT_BASIC_AUTH_FORMAT");

	private static final String ALREADY_PROCESSED = "ALREADY_PROCESSED_PAYMENT";

	private static final String NOT_FOUND_PAYMENT = "NOT_FOUND_PAYMENT";

	/** 취소에서 결과를 조회로 확인해야 하는 응답(설계서 5.2). 이미 처리됐거나 잔액이 맞지 않는다는 뜻이라 실패로 단정하지 않는다. */
	private static final Set<String> CANCEL_LOOKUP_CODES = Set.of("ALREADY_CANCELED_PAYMENT", "NOT_CANCELABLE_AMOUNT");

	private final String authorization;

	private final RestClient restClient;

	private final JsonMapper jsonMapper;

	/** 테스트에서 MockRestServiceServer에 묶은 RestClient를 넘길 수 있게 연다. */
	public TossPaymentGateway(@Nullable String secretKey, RestClient restClient, JsonMapper jsonMapper) {
		this.authorization = "Basic " + Base64.getEncoder()
				.encodeToString((requireTestSecretKey(secretKey) + ":").getBytes(StandardCharsets.UTF_8));
		this.restClient = restClient;
		this.jsonMapper = jsonMapper;
	}

	/** 운영용 생성. 연결 5초·읽기 60초 제한(D16)을 건 JDK HTTP 클라이언트를 쓴다. */
	public static TossPaymentGateway create(PaymentProperties.Toss toss, RestClient.Builder builder,
			JsonMapper jsonMapper) {
		requireTestSecretKey(toss.secretKey());
		JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(
				HttpClient.newBuilder().connectTimeout(toss.connectTimeout()).build());
		requestFactory.setReadTimeout(toss.readTimeout());
		RestClient restClient = builder.baseUrl(toss.baseUrl().toString()).requestFactory(requestFactory).build();
		return new TossPaymentGateway(toss.secretKey(), restClient, jsonMapper);
	}

	static String requireTestSecretKey(@Nullable String secretKey) {
		if (secretKey == null || !secretKey.strip().startsWith(TEST_SECRET_KEY_PREFIX)
				|| secretKey.strip().length() == TEST_SECRET_KEY_PREFIX.length()) {
			// 값은 메시지에 넣지 않는다.
			throw new IllegalStateException("MIRI_TOSS_SECRET_KEY must be a TossPayments test secret key (test_sk_)");
		}
		return secretKey.strip();
	}

	@Override
	public PaymentProvider provider() {
		return PaymentProvider.TOSS;
	}

	@Override
	public ConfirmResult confirm(String paymentKey, String orderId, int amount, UUID idempotencyKey) {
		Response response;
		try {
			response = restClient.post().uri("/v1/payments/confirm")
					.header(HttpHeaders.AUTHORIZATION, authorization)
					.header("Idempotency-Key", idempotencyKey.toString())
					.contentType(MediaType.APPLICATION_JSON)
					.body(jsonMapper.writeValueAsString(Map.of("paymentKey", paymentKey, "orderId", orderId, "amount", amount)))
					.exchange((request, clientResponse) -> read(clientResponse.getStatusCode().value(),
							clientResponse.getBody()));
		}
		catch (RestClientException ex) {
			log.warn("TossPayments confirm did not respond for orderId={}: {}", orderId, ex.getClass().getSimpleName());
			return new ConfirmResult.Unknown("NETWORK");
		}
		if (response.status() == 200) {
			PgPayment payment = parsePayment(response.body());
			if (payment != null && payment.isDone()) {
				return new ConfirmResult.Approved(payment);
			}
			return new ConfirmResult.Unknown("UNEXPECTED_STATUS");
		}
		String code = errorCode(response.body());
		if (ALREADY_PROCESSED.equals(code)) {
			return new ConfirmResult.AlreadyProcessed();
		}
		if (code == null || response.status() >= 500 || response.status() == 429 || UNKNOWN_CODES.contains(code)) {
			return new ConfirmResult.Unknown(code == null ? "HTTP_" + response.status() : code);
		}
		return new ConfirmResult.Rejected(code);
	}

	@Override
	public LookupResult findByOrderId(String orderId) {
		Response response;
		try {
			response = restClient.get().uri("/v1/payments/orders/{orderId}", orderId)
					.header(HttpHeaders.AUTHORIZATION, authorization)
					.exchange((request, clientResponse) -> read(clientResponse.getStatusCode().value(),
							clientResponse.getBody()));
		}
		catch (RestClientException ex) {
			log.warn("TossPayments lookup did not respond for orderId={}: {}", orderId, ex.getClass().getSimpleName());
			return new LookupResult.Unknown("NETWORK");
		}
		return lookupResult(response);
	}

	private LookupResult lookupResult(Response response) {
		if (response.status() == 200) {
			PgPayment payment = parsePayment(response.body());
			return payment == null ? new LookupResult.Unknown("UNPARSEABLE") : new LookupResult.Found(payment);
		}
		String code = errorCode(response.body());
		if (response.status() == 404 && NOT_FOUND_PAYMENT.equals(code)) {
			return new LookupResult.NotFound();
		}
		return new LookupResult.Unknown(code == null ? "HTTP_" + response.status() : code);
	}

	@Override
	public CancelResult cancel(String paymentKey, int cancelAmount, String cancelReason, UUID idempotencyKey) {
		Response response;
		try {
			response = restClient.post().uri("/v1/payments/{paymentKey}/cancel", paymentKey)
					.header(HttpHeaders.AUTHORIZATION, authorization)
					.header("Idempotency-Key", idempotencyKey.toString())
					.contentType(MediaType.APPLICATION_JSON)
					.body(jsonMapper.writeValueAsString(Map.of("cancelReason", cancelReason, "cancelAmount", cancelAmount)))
					.exchange((request, clientResponse) -> read(clientResponse.getStatusCode().value(),
							clientResponse.getBody()));
		}
		catch (RestClientException ex) {
			log.warn("TossPayments cancel did not respond: {}", ex.getClass().getSimpleName());
			return new CancelResult.Unknown("NETWORK");
		}
		if (response.status() == 200) {
			PgPayment payment = parsePayment(response.body());
			return payment == null ? new CancelResult.Unknown("UNPARSEABLE") : new CancelResult.Canceled(payment);
		}
		String code = errorCode(response.body());
		if (code == null || response.status() >= 500 || response.status() == 429 || UNKNOWN_CODES.contains(code)
				|| CANCEL_LOOKUP_CODES.contains(code)) {
			return new CancelResult.Unknown(code == null ? "HTTP_" + response.status() : code);
		}
		return new CancelResult.Rejected(code);
	}

	@Override
	public LookupResult findByPaymentKey(String paymentKey) {
		Response response;
		try {
			response = restClient.get().uri("/v1/payments/{paymentKey}", paymentKey)
					.header(HttpHeaders.AUTHORIZATION, authorization)
					.exchange((request, clientResponse) -> read(clientResponse.getStatusCode().value(),
							clientResponse.getBody()));
		}
		catch (RestClientException ex) {
			log.warn("TossPayments lookup by payment key did not respond: {}", ex.getClass().getSimpleName());
			return new LookupResult.Unknown("NETWORK");
		}
		return lookupResult(response);
	}

	private static Response read(int status, InputStream body) throws IOException {
		return new Response(status, new String(body.readAllBytes(), StandardCharsets.UTF_8));
	}

	private @Nullable PgPayment parsePayment(String body) {
		try {
			JsonNode node = jsonMapper.readTree(body);
			if (!node.hasNonNull("paymentKey") || !node.hasNonNull("orderId") || !node.hasNonNull("status")) {
				return null;
			}
			String approvedAt = text(node, "approvedAt");
			return new PgPayment(node.get("paymentKey").asString(), node.get("orderId").asString(),
					node.get("status").asString(), integer(node, "totalAmount"), integer(node, "balanceAmount"),
					text(node, "method"),
					instant(approvedAt),
					node.hasNonNull("isPartialCancelable") && node.get("isPartialCancelable").asBoolean(),
					cancels(node));
		}
		catch (RuntimeException ex) {
			log.warn("TossPayments response could not be parsed: {}", ex.getClass().getSimpleName());
			return null;
		}
	}

	/** 취소 이력. 거래 키가 없는 항목은 완료 판정에 쓸 수 없으므로 버린다. */
	private static List<PgPayment.PgCancel> cancels(JsonNode node) {
		List<PgPayment.PgCancel> cancels = new ArrayList<>();
		JsonNode array = node.get("cancels");
		if (array == null || !array.isArray()) {
			return cancels;
		}
		for (JsonNode cancel : array) {
			String transactionKey = text(cancel, "transactionKey");
			if (transactionKey == null || transactionKey.isBlank()) {
				continue;
			}
			String status = text(cancel, "cancelStatus");
			cancels.add(new PgPayment.PgCancel(transactionKey, integer(cancel, "cancelAmount"),
					status == null ? "" : status, instant(text(cancel, "canceledAt"))));
		}
		return cancels;
	}

	private static @Nullable Instant instant(@Nullable String value) {
		return value == null || value.isBlank() ? null : OffsetDateTime.parse(value).toInstant();
	}

	private @Nullable String errorCode(String body) {
		try {
			JsonNode node = jsonMapper.readTree(body);
			return node.hasNonNull("code") ? node.get("code").asString() : null;
		}
		catch (RuntimeException ex) {
			return null;
		}
	}

	private static @Nullable String text(JsonNode node, String field) {
		return node.hasNonNull(field) ? node.get(field).asString() : null;
	}

	private static int integer(JsonNode node, String field) {
		return node.hasNonNull(field) ? node.get(field).asInt() : 0;
	}

	private record Response(int status, String body) {
	}

}
