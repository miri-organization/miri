package com.miri.backend.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V13 일반 거래 신고의 MySQL 제약(feedback-improvement-design §5). 애플리케이션을 거치지 않고 SQL로 직접 넣어 DB가 최종
 * 방어선인지 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class TradeReportSchemaTests {

	private static final String NOW = "'2026-12-09 01:00:00'";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	private long memberId;

	private long settlementId;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, payment_required, status, created_at, updated_at) "
				+ "VALUES (1, ?, 1, '제목', '장소', '2026-12-09 01:30:00', '2026-12-09 02:00:00', 6, 0, TRUE, "
				+ "'OPEN', " + NOW + ", " + NOW + ")", hostId);
		jdbcTemplate.update("INSERT INTO payment (recruitment_id, member_id, order_id, provider, amount, order_fingerprint, "
				+ "status, payment_key, approved_at, partial_cancelable, failed_at, confirm_started_at, "
				+ "confirm_idempotency_key, created_at, updated_at) VALUES (1, ?, 'miri-order-1', 'TOSS', 3000, "
				+ "UNHEX(SHA2('order', 256)), 'PAID', 'pk-1', " + NOW + ", TRUE, NULL, NULL, "
				+ "UNHEX(REPLACE(UUID(), '-', '')), UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", memberId);
		long paymentId = jdbcTemplate.queryForObject("SELECT id FROM payment WHERE order_id = 'miri-order-1'",
				Long.class);
		jdbcTemplate.update("INSERT INTO settlement (payment_id, amount, status, created_at, updated_at) "
				+ "VALUES (?, 3000, 'WAITING', UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", paymentId);
		settlementId = jdbcTemplate.queryForObject("SELECT id FROM settlement WHERE payment_id = ?", Long.class,
				paymentId);
	}

	@Test
	void appliesV13MigrationWithUniqueDirectionKey() {
		assertThat(jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class))
				.contains("12", "13");
		assertThat(jdbcTemplate.queryForList("""
				SELECT column_name FROM information_schema.statistics
				WHERE table_schema = DATABASE() AND table_name = 'trade_report' AND index_name = ?
				ORDER BY seq_in_index""", String.class, "uk_trade_report_settlement_reporter"))
				.containsExactly("settlement_id", "reporter_id");
	}

	// 정산 몫·신고자 방향당 한 건. 반대 방향은 따로 들어간다.
	@Test
	void allowsOneReportPerSettlementAndReporter() {
		assertThatCode(() -> insert(settlementId, memberId, hostId, "'NO_SHOW'", "'설명'")).doesNotThrowAnyException();
		assertThatCode(() -> insert(settlementId, hostId, memberId, "'NO_SHOW'", "'설명'")).doesNotThrowAnyException();
		assertViolates(() -> insert(settlementId, memberId, hostId, "'OTHER'", "'다른 설명'"),
				"uk_trade_report_settlement_reporter");
	}

	@Test
	void rejectsSelfReportUnknownReasonAndInvalidDetail() {
		assertViolates(() -> insert(settlementId, memberId, memberId, "'NO_SHOW'", "'설명'"), "ck_trade_report_parties");
		assertViolates(() -> insert(settlementId, memberId, hostId, "'SPAM'", "'설명'"), "ck_trade_report_reason");
		assertViolates(() -> insert(settlementId, memberId, hostId, "'no_show'", "'설명'"), "ck_trade_report_reason");
		assertViolates(() -> insert(settlementId, memberId, hostId, "'NO_SHOW'", "''"), "ck_trade_report_detail");
		assertThatThrownBy(() -> insert(settlementId, memberId, hostId, "'NO_SHOW'", "REPEAT('가', 301)"))
				.isInstanceOf(DataAccessException.class);
		assertThatThrownBy(() -> insert(settlementId, memberId, hostId, "'NO_SHOW'", "NULL"))
				.isInstanceOf(DataAccessException.class);
		// 300자(코드 포인트)는 4바이트 문자여도 들어간다.
		assertThatCode(() -> insert(settlementId, memberId, hostId, "'NO_SHOW'", "REPEAT('😀', 300)"))
				.doesNotThrowAnyException();
	}

	@Test
	void rejectsDanglingReferences() {
		assertViolates(() -> insert(999_999L, memberId, hostId, "'NO_SHOW'", "'설명'"), "fk_trade_report_settlement");
		assertViolates(() -> insert(settlementId, 999_999L, hostId, "'NO_SHOW'", "'설명'"), "fk_trade_report_reporter");
		assertViolates(() -> insert(settlementId, memberId, 999_999L, "'NO_SHOW'", "'설명'"), "fk_trade_report_reported");
	}

	private void insert(long settlement, long reporter, long reported, String reason, String detail) {
		jdbcTemplate.update("INSERT INTO trade_report (settlement_id, reporter_id, reported_id, reason_code, detail, "
				+ "created_at) VALUES (?, ?, ?, " + reason + ", " + detail + ", " + NOW + ")", settlement, reporter,
				reported);
	}

	private static void assertViolates(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String constraint) {
		assertThatThrownBy(call).isInstanceOf(DataAccessException.class).hasMessageContaining(constraint);
	}

}
