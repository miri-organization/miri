package com.miri.backend.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V9 결제 스키마의 CHECK·UNIQUE·생성 컬럼을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class PaymentSchemaTests {

	private static final String PAID = "'PAID', 'pk-%s', '2026-12-01 05:10:00', TRUE, NULL, NULL";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	private long memberId;

	private long otherId;

	private int sequence;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		memberId = fixture.member("lee@example.com", "lee");
		otherId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, status, created_at, updated_at) VALUES (1, ?, 1, "
				+ "'제목', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, 'OPEN', UTC_TIMESTAMP(6), "
				+ "UTC_TIMESTAMP(6))", hostId);
	}

	@Test
	void appliesV9Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		assertThat(versions).contains("9");
	}

	// 기존 모집은 결제 없는 모집이다(D3, 하위 호환).
	@Test
	void defaultsPaymentRequiredToFalse() {
		assertThat(jdbcTemplate.queryForObject("SELECT payment_required FROM recruitment WHERE id = 1", Boolean.class))
				.isFalse();
	}

	// D15: 결제 금액 100~1,000,000원.
	@ParameterizedTest
	@ValueSource(ints = { 100, 1_000_000 })
	void acceptsPaymentAmountBoundaries(int amount) {
		assertThatCode(() -> insertPayment(memberId, amount, "'READY', NULL, NULL, NULL, NULL, NULL"))
				.doesNotThrowAnyException();
	}

	@ParameterizedTest
	@ValueSource(ints = { 99, 0, 1_000_001 })
	void rejectsPaymentAmountOutOfRange(int amount) {
		assertViolates(() -> insertPayment(memberId, amount, "'READY', NULL, NULL, NULL, NULL, NULL"),
				"ck_payment_amount");
	}

	// 상태별 필수 컬럼(status, payment_key, approved_at, partial_cancelable, failed_at, confirm_started_at).
	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"'READY', NULL, NULL, NULL, NULL, NULL",
			"'CONFIRMING', 'pk-c', NULL, NULL, NULL, '2026-12-01 05:09:00'",
			"'PAID', 'pk-p', '2026-12-01 05:10:00', TRUE, NULL, '2026-12-01 05:09:00'",
			"'FAILED', NULL, NULL, NULL, '2026-12-01 05:10:00', NULL",
			"'FAILED', 'pk-f', NULL, NULL, '2026-12-01 05:10:00', '2026-12-01 05:09:00'" })
	void acceptsConsistentPaymentStates(String state) {
		assertThatCode(() -> insertPayment(memberId, 9000, state)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"'READY', 'pk', NULL, NULL, NULL, NULL",
			"'CONFIRMING', NULL, NULL, NULL, NULL, '2026-12-01 05:09:00'",
			"'CONFIRMING', 'pk', NULL, NULL, NULL, NULL",
			"'PAID', 'pk', NULL, TRUE, NULL, NULL",
			"'PAID', 'pk', '2026-12-01 05:10:00', NULL, NULL, NULL",
			"'PAID', NULL, '2026-12-01 05:10:00', TRUE, NULL, NULL",
			"'FAILED', NULL, NULL, NULL, NULL, NULL",
			"'FAILED', NULL, '2026-12-01 05:10:00', NULL, '2026-12-01 05:10:00', NULL" })
	void rejectsInconsistentPaymentStates(String state) {
		assertViolates(() -> insertPayment(memberId, 9000, state), "ck_payment_state");
	}

	// 모집·회원당 승인 처리 중이거나 유효한 결제는 하나다(uk_payment_active).
	@Test
	void allowsOnlyOneActivePaymentPerMember() {
		insertPayment(memberId, 9000, "'CONFIRMING', 'pk-1', NULL, NULL, NULL, '2026-12-01 05:09:00'");

		assertThatThrownBy(() -> insertPayment(memberId, 9000, PAID.formatted("2")))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_active");
		assertThatCode(() -> insertPayment(otherId, 9000, PAID.formatted("3"))).doesNotThrowAnyException();
		assertThatCode(() -> insertPayment(memberId, 9000, "'READY', NULL, NULL, NULL, NULL, NULL"))
				.doesNotThrowAnyException();
		assertThatCode(() -> insertPayment(memberId, 9000, "'FAILED', NULL, NULL, NULL, '2026-12-01 05:10:00', NULL"))
				.doesNotThrowAnyException();
	}

	// 환불 "완료" 금액이 결제 금액에 이르러야 슬롯이 풀린다. 예약만으로는 풀리지 않는다(D5).
	@Test
	void releasesActiveSlotOnlyAfterFullRefundCompletes() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));
		jdbcTemplate.update("UPDATE payment SET refund_reserved_amount = 9000 WHERE id = ?", paid);
		assertThat(activeMember(paid)).isEqualTo(memberId);
		assertThatThrownBy(() -> insertPayment(memberId, 9000, PAID.formatted("2")))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_active");

		jdbcTemplate.update("UPDATE payment SET refunded_amount = 9000 WHERE id = ?", paid);

		assertThat(activeMember(paid)).isNull();
		assertThatCode(() -> insertPayment(memberId, 9000, PAID.formatted("3"))).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource({ "0, 0", "4500, 0", "4500, 4500", "9000, 9000" })
	void acceptsConsistentRefundAmounts(int reserved, int refunded) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("r"));

		assertThatCode(() -> updateRefund(paid, reserved, refunded)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource({ "4500, 4501", "9001, 0", "0, -1" })
	void rejectsInconsistentRefundAmounts(int reserved, int refunded) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("r"));

		assertViolates(() -> updateRefund(paid, reserved, refunded), "ck_payment_refund");
	}

	@Test
	void reservesRefundOnlyForPaidPayments() {
		long ready = insertPayment(memberId, 9000, "'READY', NULL, NULL, NULL, NULL, NULL");

		assertViolates(() -> updateRefund(ready, 100, 0), "ck_payment_refund_paid");
	}

	@Test
	void keepsOrderIdAndIdempotencyKeysUnique() {
		insertPayment(memberId, 9000, "'READY', NULL, NULL, NULL, NULL, NULL");

		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO payment (recruitment_id, member_id, order_id, provider, "
				+ "amount, order_fingerprint, status, confirm_idempotency_key, created_at, updated_at) VALUES (1, ?, "
				+ "'miri-order-1', 'TOSS', 9000, UNHEX(SHA2('x', 256)), 'READY', UNHEX(REPLACE(UUID(), '-', '')), "
				+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", otherId))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_order_id");
	}

	@Test
	void rejectsUnknownProviderAndStatus() {
		assertViolates(() -> jdbcTemplate.update("INSERT INTO payment (recruitment_id, member_id, order_id, provider, "
				+ "amount, order_fingerprint, status, confirm_idempotency_key, created_at, updated_at) VALUES (1, ?, "
				+ "'miri-x', 'LIVE', 9000, UNHEX(SHA2('x', 256)), 'READY', UNHEX(REPLACE(UUID(), '-', '')), "
				+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", memberId), "ck_payment_provider");
		// 알 수 없는 상태는 ck_payment_status와 ck_payment_state를 함께 어긴다. MySQL은 그중 하나만 보고한다.
		assertThatThrownBy(() -> insertPayment(memberId, 9000, "'CANCELED', NULL, NULL, NULL, NULL, NULL"))
				.isInstanceOf(DataAccessException.class)
				.hasMessageMatching("(?s).*Check constraint 'ck_payment_(status|state)' is violated.*");
	}

	@Test
	void rejectsUnknownSettlementHoldReason() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("h"));

		assertThatThrownBy(() -> insertSettlement(paid, 4500,
				"'ON_HOLD', 'DISPUTE', '사유', NULL, '2026-12-01 06:00:00', NULL"))
				.isInstanceOf(DataAccessException.class)
				.hasMessageMatching("(?s).*Check constraint 'ck_settlement_(hold_reason|state)' is violated.*");
	}

	// 같은 사유의 진행 중·완료 환불은 결제당 하나다(이중 환불 방지).
	@Test
	void allowsOneActiveRefundPerReason() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));
		insertCancel(paid, "PURCHASE_ADJUSTMENT", 1000, "'PENDING', NULL, NULL, NULL");

		assertThatThrownBy(() -> insertCancel(paid, "PURCHASE_ADJUSTMENT", 500, "'PENDING', NULL, NULL, NULL"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_cancel_reason");
		assertThatThrownBy(() -> insertCancel(paid, "PURCHASE_ADJUSTMENT", 500,
				"'DONE', 'tx-dup', '2026-12-01 05:20:00', NULL"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_cancel_reason");
		assertThatCode(() -> insertCancel(paid, "RECRUITMENT_CANCELLED", 8000, "'PENDING', NULL, NULL, NULL"))
				.doesNotThrowAnyException();
	}

	// Codex 9-1 결함 3: 확정 실패한 참여자 취소는 새 행으로 다시 요청할 수 있고, 완료된 뒤에는 다시 만들 수 없다.
	@Test
	void allowsParticipantCancellationRetryOnlyAfterFailure() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));
		insertCancel(paid, "PARTICIPANT_CANCELLED", 9000, "'FAILED', NULL, NULL, 'NOT_CANCELABLE_PAYMENT'");
		insertCancel(paid, "PARTICIPANT_CANCELLED", 9000, "'FAILED', NULL, NULL, 'NOT_CANCELABLE_PAYMENT'");

		long retry = insertCancel(paid, "PARTICIPANT_CANCELLED", 9000, "'PENDING', NULL, NULL, NULL");
		assertThatThrownBy(() -> insertCancel(paid, "PARTICIPANT_CANCELLED", 9000, "'PENDING', NULL, NULL, NULL"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_cancel_reason");

		jdbcTemplate.update("UPDATE payment_cancel SET status = 'DONE', transaction_key = 'tx-retry', "
				+ "canceled_at = '2026-12-01 05:20:00' WHERE id = ?", retry);
		assertThatThrownBy(() -> insertCancel(paid, "PARTICIPANT_CANCELLED", 9000, "'PENDING', NULL, NULL, NULL"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_payment_cancel_reason");
	}

	// Codex 9-1 결함 1: 정산은 모집 컬럼을 두지 않고 결제에서 모집을 도출한다.
	@Test
	void derivesSettlementRecruitmentFromPayment() {
		assertThat(jdbcTemplate.queryForList("SELECT column_name FROM information_schema.columns "
				+ "WHERE table_schema = DATABASE() AND table_name = 'settlement'", String.class))
				.doesNotContain("recruitment_id").contains("payment_id");
	}

	// (status, transaction_key, canceled_at, last_error_code)
	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = { "'PENDING', NULL, NULL, NULL", "'PENDING', NULL, NULL, 'PROVIDER_ERROR'",
			"'DONE', 'tx-1', '2026-12-01 05:20:00', NULL", "'FAILED', NULL, NULL, 'NOT_PARTIAL_CANCELABLE'" })
	void acceptsConsistentRefundStates(String state) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));

		assertThatCode(() -> insertCancel(paid, "PURCHASE_ADJUSTMENT", 50, state)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = { "'PENDING', 'tx-1', NULL, NULL", "'PENDING', NULL, '2026-12-01 05:20:00', NULL",
			"'DONE', NULL, '2026-12-01 05:20:00', NULL", "'DONE', 'tx-1', NULL, NULL",
			"'FAILED', NULL, NULL, NULL", "'FAILED', NULL, '2026-12-01 05:20:00', 'X'" })
	void rejectsInconsistentRefundStates(String state) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));

		assertViolates(() -> insertCancel(paid, "PURCHASE_ADJUSTMENT", 50, state), "ck_payment_cancel_state");
	}

	@Test
	void rejectsUnknownRefundReasonAndInvalidAmount() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));

		assertViolates(() -> insertCancel(paid, "LATE_APPROVAL", 100, "'PENDING', NULL, NULL, NULL"),
				"ck_payment_cancel_reason");
		assertViolates(() -> insertCancel(paid, "PURCHASE_ADJUSTMENT", 0, "'PENDING', NULL, NULL, NULL"),
				"ck_payment_cancel_amount");
	}

	// (status, hold_reason, issue_reason, received_at, held_at, released_at)
	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"'WAITING', NULL, NULL, NULL, NULL, NULL",
			"'WAITING', NULL, NULL, '2026-12-01 06:00:00', NULL, NULL",
			"'ON_HOLD', 'NON_RECEIPT', '못 받음', NULL, '2026-12-01 06:00:00', NULL",
			"'ON_HOLD', 'REFUND_INCOMPLETE', NULL, NULL, '2026-12-01 06:00:00', NULL",
			"'RELEASED', NULL, NULL, '2026-12-01 06:00:00', NULL, '2026-12-01 06:00:00'" })
	void acceptsConsistentSettlementStates(String state) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));

		assertThatCode(() -> insertSettlement(paid, 1, state)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"'WAITING', 'NON_RECEIPT', '못 받음', NULL, '2026-12-01 06:00:00', NULL",
			"'WAITING', NULL, NULL, '2026-12-01 06:00:00', NULL, '2026-12-01 06:00:00'",
			"'ON_HOLD', 'NON_RECEIPT', NULL, NULL, '2026-12-01 06:00:00', NULL",
			"'ON_HOLD', NULL, NULL, NULL, '2026-12-01 06:00:00', NULL",
			"'ON_HOLD', 'REFUND_INCOMPLETE', NULL, NULL, NULL, NULL",
			"'RELEASED', NULL, NULL, NULL, NULL, '2026-12-01 06:00:00'",
			"'RELEASED', 'NON_RECEIPT', '못 받음', '2026-12-01 06:00:00', NULL, '2026-12-01 06:00:00'" })
	void rejectsInconsistentSettlementStates(String state) {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));

		assertViolates(() -> insertSettlement(paid, 4500, state), "ck_settlement_state");
	}

	@Test
	void allowsOneSettlementPerPayment() {
		long paid = insertPayment(memberId, 9000, PAID.formatted("1"));
		insertSettlement(paid, 4500, "'WAITING', NULL, NULL, NULL, NULL, NULL");

		assertThatThrownBy(() -> insertSettlement(paid, 4500, "'WAITING', NULL, NULL, NULL, NULL, NULL"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_settlement_payment");
		assertViolates(() -> insertSettlement(insertPayment(otherId, 9000, PAID.formatted("2")), 0,
				"'WAITING', NULL, NULL, NULL, NULL, NULL"), "ck_settlement_amount");
	}

	private long insertPayment(long member, int amount, String state) {
		sequence++;
		jdbcTemplate.update("INSERT INTO payment (recruitment_id, member_id, order_id, provider, amount, order_fingerprint, "
				+ "status, payment_key, approved_at, partial_cancelable, failed_at, confirm_started_at, "
				+ "confirm_idempotency_key, created_at, updated_at) VALUES (1, ?, 'miri-order-" + sequence + "', 'TOSS', "
				+ amount + ", UNHEX(SHA2('order', 256)), " + state + ", UNHEX(REPLACE(UUID(), '-', '')), "
				+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", member);
		return jdbcTemplate.queryForObject("SELECT id FROM payment WHERE order_id = ?", Long.class,
				"miri-order-" + sequence);
	}

	private void updateRefund(long paymentId, int reserved, int refunded) {
		jdbcTemplate.update("UPDATE payment SET refund_reserved_amount = ?, refunded_amount = ? WHERE id = ?", reserved,
				refunded, paymentId);
	}

	private Long activeMember(long paymentId) {
		return jdbcTemplate.queryForObject("SELECT active_member_id FROM payment WHERE id = ?", Long.class, paymentId);
	}

	private long insertCancel(long paymentId, String reason, int amount, String state) {
		jdbcTemplate.update("INSERT INTO payment_cancel (payment_id, reason_type, amount, idempotency_key, status, "
				+ "transaction_key, canceled_at, last_error_code, created_at, updated_at) VALUES (?, ?, ?, "
				+ "UNHEX(REPLACE(UUID(), '-', '')), " + state + ", UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", paymentId,
				reason, amount);
		return jdbcTemplate.queryForObject("SELECT MAX(id) FROM payment_cancel", Long.class);
	}

	private void insertSettlement(long paymentId, int amount, String state) {
		jdbcTemplate.update("INSERT INTO settlement (payment_id, amount, status, hold_reason, "
				+ "issue_reason, received_at, held_at, released_at, created_at, updated_at) VALUES (?, ?, " + state
				+ ", UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", paymentId, amount);
	}

	private static void assertViolates(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String constraint) {
		assertThatThrownBy(call).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

}
