package com.miri.backend.payment.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.miri.backend.payment.PaymentProperties;

import tools.jackson.databind.json.JsonMapper;

/**
 * 토스페이먼츠 클라이언트 계약(설계서 2.2·19장). 실제 토스 API를 부르지 않는다. 응답 본문은 PoC에서 받은 Payment 객체 형태다.
 */
class TossPaymentGatewayTests {

	private static final String BASE = "https://api.tosspayments.com";

	/** 형식만 맞춘 가짜 테스트 키. 실제 키가 아니다. */
	private static final String SECRET = "test_sk_contract0000000000";

	private static final UUID KEY = UUID.fromString("11111111-2222-3333-4444-555555555555");

	private final JsonMapper jsonMapper = JsonMapper.builder().build();

	private MockRestServiceServer server;

	private TossPaymentGateway gateway;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
		server = MockRestServiceServer.bindTo(builder).build();
		gateway = new TossPaymentGateway(SECRET, builder.build(), jsonMapper);
	}

	@Test
	void confirmsWithBasicAuthIdempotencyKeyAndServerAmount() {
		String basic = "Basic " + Base64.getEncoder().encodeToString((SECRET + ":").getBytes(StandardCharsets.UTF_8));
		server.expect(requestTo(BASE + "/v1/payments/confirm")).andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", basic))
				.andExpect(header("Idempotency-Key", KEY.toString()))
				.andExpect(content().json("{\"paymentKey\":\"tgen_pk\",\"orderId\":\"miri-o1\",\"amount\":9000}", true))
				.andRespond(withSuccess(payment("DONE", 9000, 9000, "2026-12-08T14:10:39+09:00"),
						MediaType.APPLICATION_JSON));

		ConfirmResult result = gateway.confirm("tgen_pk", "miri-o1", 9000, KEY);

		assertThat(result).isInstanceOfSatisfying(ConfirmResult.Approved.class, approved -> {
			PgPayment pg = approved.payment();
			assertThat(pg.isDone()).isTrue();
			assertThat(pg.totalAmount()).isEqualTo(9000);
			assertThat(pg.partialCancelable()).isTrue();
			assertThat(pg.method()).isEqualTo("간편결제");
			assertThat(pg.approvedAt()).isEqualTo(Instant.parse("2026-12-08T05:10:39Z"));
		});
		server.verify();
	}

	// 확정 실패: 같은 요청을 다시 보내도 승인되지 않는 오류.
	@ParameterizedTest
	@CsvSource({ "403, REJECT_CARD_PAYMENT", "404, NOT_FOUND_PAYMENT_SESSION", "400, BELOW_MINIMUM_AMOUNT",
			"403, REJECT_CARD_COMPANY" })
	void mapsDefinitiveErrorsToRejected(int status, String code) {
		respondError(HttpMethod.POST, "/v1/payments/confirm", status, code);

		assertThat(gateway.confirm("tgen_pk", "miri-o1", 9000, KEY))
				.isEqualTo(new ConfirmResult.Rejected(code));
	}

	// 결과 미확정: 실패로 단정하지 않는다.
	@ParameterizedTest
	@CsvSource({ "409, IDEMPOTENT_REQUEST_PROCESSING", "400, PROVIDER_ERROR", "500, FAILED_INTERNAL_SYSTEM_PROCESSING",
			"500, FAILED_PAYMENT_INTERNAL_SYSTEM_PROCESSING", "401, UNAUTHORIZED_KEY", "502, BAD_GATEWAY" })
	void mapsUncertainErrorsToUnknown(int status, String code) {
		respondError(HttpMethod.POST, "/v1/payments/confirm", status, code);

		assertThat(gateway.confirm("tgen_pk", "miri-o1", 9000, KEY)).isInstanceOf(ConfirmResult.Unknown.class);
	}

	@Test
	void mapsAlreadyProcessedSeparately() {
		respondError(HttpMethod.POST, "/v1/payments/confirm", 400, "ALREADY_PROCESSED_PAYMENT");

		assertThat(gateway.confirm("tgen_pk", "miri-o1", 9000, KEY)).isInstanceOf(ConfirmResult.AlreadyProcessed.class);
	}

	@Test
	void treatsNonJsonOrNonDoneSuccessAsUnknown() {
		server.expect(requestTo(BASE + "/v1/payments/confirm"))
				.andRespond(withStatus(HttpStatus.BAD_GATEWAY).body("<html>gateway</html>"));
		assertThat(gateway.confirm("tgen_pk", "miri-o1", 9000, KEY)).isInstanceOf(ConfirmResult.Unknown.class);

		server.reset();
		server.expect(requestTo(BASE + "/v1/payments/confirm"))
				.andRespond(withSuccess(payment("IN_PROGRESS", 9000, 9000, null), MediaType.APPLICATION_JSON));
		assertThat(gateway.confirm("tgen_pk", "miri-o1", 9000, KEY)).isInstanceOf(ConfirmResult.Unknown.class);
	}

	@Test
	void looksUpByOrderId() {
		server.expect(requestTo(BASE + "/v1/payments/orders/miri-o1")).andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess(payment("DONE", 9000, 9000, "2026-12-08T14:10:39+09:00"),
						MediaType.APPLICATION_JSON));
		assertThat(gateway.findByOrderId("miri-o1")).isInstanceOf(LookupResult.Found.class);

		server.reset();
		respondError(HttpMethod.GET, "/v1/payments/orders/miri-o1", 404, "NOT_FOUND_PAYMENT");
		assertThat(gateway.findByOrderId("miri-o1")).isInstanceOf(LookupResult.NotFound.class);

		server.reset();
		respondError(HttpMethod.GET, "/v1/payments/orders/miri-o1", 500, "FAILED_PAYMENT_INTERNAL_SYSTEM_PROCESSING");
		assertThat(gateway.findByOrderId("miri-o1")).isInstanceOf(LookupResult.Unknown.class);
	}

	// PoC P9: 잔액 0이 돼도 PARTIAL_CANCELED가 남는다. 조회 결과는 상태값을 그대로 전달한다.
	@Test
	void keepsPgStatusAndBalanceAsReturned() {
		server.expect(requestTo(BASE + "/v1/payments/orders/miri-o1"))
				.andRespond(withSuccess(payment("PARTIAL_CANCELED", 10000, 0, "2026-12-08T14:10:39+09:00"),
						MediaType.APPLICATION_JSON));

		PgPayment pg = ((LookupResult.Found) gateway.findByOrderId("miri-o1")).payment();

		assertThat(pg.status()).isEqualTo("PARTIAL_CANCELED");
		assertThat(pg.balanceAmount()).isZero();
		assertThat(pg.isDone()).isFalse();
	}

	// ── 취소(9-3) ──

	// 부분 취소: 고정 멱등키와 서버가 정한 금액·사유를 보내고, 잔액과 취소 이력을 그대로 받는다(완료 판정은 서비스가 한다).
	@Test
	void cancelsWithIdempotencyKeyAndServerAmount() {
		server.expect(requestTo(BASE + "/v1/payments/tgen_pk/cancel")).andExpect(method(HttpMethod.POST))
				.andExpect(header("Idempotency-Key", KEY.toString()))
				.andExpect(content().json("{\"cancelReason\":\"구매 확정 차액 환불\",\"cancelAmount\":4000}", true))
				.andRespond(withSuccess(canceled("PARTIAL_CANCELED", 10000, 6000,
						cancel("tx-1", 4000, "DONE", "2026-12-08T15:00:00+09:00")), MediaType.APPLICATION_JSON));

		CancelResult result = gateway.cancel("tgen_pk", 4000, "구매 확정 차액 환불", KEY);

		assertThat(result).isInstanceOfSatisfying(CancelResult.Canceled.class, canceled -> {
			PgPayment pg = canceled.payment();
			assertThat(pg.balanceAmount()).isEqualTo(6000);
			assertThat(pg.doneCancelAmount()).isEqualTo(4000);
			assertThat(pg.cancels()).singleElement().isEqualTo(new PgPayment.PgCancel("tx-1", 4000, "DONE",
					Instant.parse("2026-12-08T06:00:00Z")));
		});
		server.verify();
	}

	@ParameterizedTest
	@CsvSource({ "403, NOT_CANCELABLE_PAYMENT", "403, FORBIDDEN_REQUEST", "404, NOT_FOUND_PAYMENT" })
	void mapsDefinitiveCancelErrorsToRejected(int status, String code) {
		respondError(HttpMethod.POST, "/v1/payments/tgen_pk/cancel", status, code);

		assertThat(gateway.cancel("tgen_pk", 4000, "사유", KEY)).isEqualTo(new CancelResult.Rejected(code));
	}

	// 이미 취소됐거나 금액이 맞지 않는다는 응답, 처리 중 멱등 요청, 5xx는 실패로 단정하지 않고 조회로 확인한다(설계서 5.2).
	@ParameterizedTest
	@CsvSource({ "400, ALREADY_CANCELED_PAYMENT", "403, NOT_CANCELABLE_AMOUNT", "409, IDEMPOTENT_REQUEST_PROCESSING",
			"500, FAILED_INTERNAL_SYSTEM_PROCESSING", "400, PROVIDER_ERROR" })
	void mapsUncertainCancelErrorsToUnknown(int status, String code) {
		respondError(HttpMethod.POST, "/v1/payments/tgen_pk/cancel", status, code);

		assertThat(gateway.cancel("tgen_pk", 4000, "사유", KEY)).isEqualTo(new CancelResult.Unknown(code));
	}

	@Test
	void looksUpByPaymentKeyWithCancels() {
		server.expect(requestTo(BASE + "/v1/payments/tgen_pk")).andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess(canceled("PARTIAL_CANCELED", 10000, 0,
						cancel("tx-1", 4000, "DONE", "2026-12-08T15:00:00+09:00"),
						cancel("tx-2", 6000, "DONE", "2026-12-08T15:01:00+09:00")), MediaType.APPLICATION_JSON));
		PgPayment pg = ((LookupResult.Found) gateway.findByPaymentKey("tgen_pk")).payment();
		assertThat(pg.doneCancelAmount()).isEqualTo(10000);
		assertThat(pg.balanceAmount()).isZero();

		server.reset();
		respondError(HttpMethod.GET, "/v1/payments/tgen_pk", 404, "NOT_FOUND_PAYMENT");
		assertThat(gateway.findByPaymentKey("tgen_pk")).isInstanceOf(LookupResult.NotFound.class);
	}

	// 라이브 키·빈 키·클라이언트 키는 기동을 막는다. 메시지에 값을 넣지 않는다.
	@ParameterizedTest
	@ValueSource(strings = { "live_sk_abc", "test_ck_abc", "test_gsk_abc", "test_sk_", "  ", "" })
	void rejectsNonTestSecretKeys(String key) {
		Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
				() -> new TossPaymentGateway(key, RestClient.create(), jsonMapper));
		assertThat(thrown).isInstanceOf(IllegalStateException.class);
		// 메시지는 접두사 규칙만 알리고 입력값은 담지 않는다.
		assertThat(thrown.getMessage()).doesNotContain("live_sk_abc", "test_ck_abc", "test_gsk_abc");
		assertThatThrownBy(() -> new TossPaymentGateway(null, RestClient.create(), jsonMapper))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void masksSecretKeyInProperties() {
		PaymentProperties.Toss toss = new PaymentProperties.Toss(URI.create(BASE), SECRET, Duration.ofSeconds(5),
				Duration.ofSeconds(60));

		assertThat(toss.toString()).doesNotContain(SECRET).contains("***");
	}

	// 장애 주입: 응답하지 않는 서버에서 읽기 제한이 지나면 결과 미확정이다(PG 처리 여부를 모름).
	@Test
	void treatsReadTimeoutAsUnknown() throws Exception {
		ExecutorService executor = Executors.newSingleThreadExecutor();
		try (ServerSocket silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			executor.submit(() -> {
				try (Socket ignored = silent.accept()) {
					Thread.sleep(5_000);
				}
				return null;
			});
			PaymentProperties.Toss toss = new PaymentProperties.Toss(
					URI.create("http://127.0.0.1:" + silent.getLocalPort()), SECRET, Duration.ofSeconds(2),
					Duration.ofMillis(300));
			TossPaymentGateway slow = TossPaymentGateway.create(toss, RestClient.builder(), jsonMapper);

			long started = System.nanoTime();
			ConfirmResult result = slow.confirm("tgen_pk", "miri-o1", 9000, KEY);

			assertThat(result).isEqualTo(new ConfirmResult.Unknown("NETWORK"));
			assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(4));
		}
		finally {
			executor.shutdownNow();
		}
	}

	// 연결 자체가 거부되면 결과 미확정이다.
	@Test
	void treatsConnectionFailureAsUnknown() throws IOException {
		int port;
		try (ServerSocket closed = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			port = closed.getLocalPort();
		}
		PaymentProperties.Toss toss = new PaymentProperties.Toss(URI.create("http://127.0.0.1:" + port), SECRET,
				Duration.ofSeconds(1), Duration.ofSeconds(1));

		assertThat(TossPaymentGateway.create(toss, RestClient.builder(), jsonMapper).findByOrderId("miri-o1"))
				.isEqualTo(new LookupResult.Unknown("NETWORK"));
	}

	private void respondError(HttpMethod httpMethod, String path, int status, String code) {
		server.expect(requestTo(BASE + path)).andExpect(method(httpMethod))
				.andRespond(withStatus(HttpStatus.valueOf(status)).contentType(MediaType.APPLICATION_JSON)
						.body("{\"code\":\"" + code + "\",\"message\":\"메시지\"}"));
	}

	private static String canceled(String status, int total, int balance, String... cancels) {
		return payment(status, total, balance, "2026-12-08T14:10:39+09:00")
				.replace("\"cancels\":[]", "\"cancels\":[" + String.join(",", cancels) + "]");
	}

	private static String cancel(String transactionKey, int amount, String status, String canceledAt) {
		return """
				{"transactionKey":"%s","cancelReason":"사유","cancelAmount":%d,"cancelStatus":"%s","canceledAt":"%s",
				"refundableAmount":0}""".formatted(transactionKey, amount, status, canceledAt);
	}

	private static String payment(String status, int total, int balance, String approvedAt) {
		return """
				{"mId":"tvivarepublica","version":"2022-11-16","paymentKey":"tgen_pk","orderId":"miri-o1",
				"orderName":"MIRI 커피","status":"%s","method":"간편결제","currency":"KRW","totalAmount":%d,
				"balanceAmount":%d,"isPartialCancelable":true,"approvedAt":%s,"secret":"ps_secret_value",
				"cancels":[]}""".formatted(status, total, balance, approvedAt == null ? "null" : "\"" + approvedAt + "\"");
	}

}
