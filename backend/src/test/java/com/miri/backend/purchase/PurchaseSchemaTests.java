package com.miri.backend.purchase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V6 마이그레이션의 구매 컬럼과 CHECK를 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 * MySQL의 CHECK 위반(3819)은 Spring이 DataIntegrityViolationException으로 분류하지 않는다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class PurchaseSchemaTests {

	private static final String CLOSED = "'2026-12-01 05:30:00'";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		long memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		insertRecruitment(1, "PURCHASING", CLOSED, "'2026-12-01 05:40:00'", "NULL", "NULL", "NULL");
		jdbcTemplate.update("INSERT INTO participation (id, recruitment_id, member_id, created_at, updated_at) "
				+ "VALUES (10, 1, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", memberId);
		jdbcTemplate.update("INSERT INTO order_item (id, participation_id, menu_id, menu_name, base_price, unit_price, "
				+ "quantity, created_at, updated_at) VALUES (100, 10, 101, '크로플', 3000, 3000, 3, UTC_TIMESTAMP(6), "
				+ "UTC_TIMESTAMP(6))");
	}

	@Test
	void appliesV6Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		assertThat(versions).startsWith("1", "2", "3", "4", "5", "6");
	}

	// 기존 행에 적용되도록 새 컬럼은 NULL이거나 기본값이 있다.
	@Test
	void addsColumnsWithNullOrDefault() {
		assertThat(jdbcTemplate.queryForMap("SELECT confirmed_at, completed_at FROM recruitment WHERE id = 1"))
				.containsEntry("confirmed_at", null).containsEntry("completed_at", null);
		assertThat(jdbcTemplate.queryForMap(
				"SELECT requested_amount, amount_recheck_required FROM participation WHERE id = 10"))
				.containsEntry("requested_amount", null).containsEntry("amount_recheck_required", false);
		assertThat(jdbcTemplate.queryForMap("SELECT actual_quantity, shortage_reason FROM order_item WHERE id = 100"))
				.containsEntry("actual_quantity", null).containsEntry("shortage_reason", null);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"OPEN | NULL | NULL | NULL | NULL | NULL",
			"CLOSED | " + CLOSED + " | NULL | NULL | NULL | NULL",
			"PURCHASE_CONFIRMED | " + CLOSED + " | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | NULL | NULL",
			// 같은 시각도 순서를 어기지 않는다.
			"COMPLETED | " + CLOSED + " | '2026-12-01 05:40:00' | '2026-12-01 05:40:00' | '2026-12-01 05:40:00' | NULL",
			"COMPLETED | " + CLOSED + " | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | '2026-12-01 06:10:00' | NULL",
			// PURCHASING에서 취소하면 구매 시작 시각이 남는다.
			"CANCELLED | " + CLOSED + " | '2026-12-01 05:40:00' | NULL | NULL | '2026-12-01 05:45:00'",
			"CANCELLED | NULL | NULL | NULL | NULL | '2026-12-01 05:10:00'" })
	void acceptsConsistentPurchaseTimes(String status, String closedAt, String startedAt, String confirmedAt,
			String completedAt, String cancelledAt) {
		assertThatCode(() -> insertRecruitment(2, status, closedAt, startedAt, confirmedAt, completedAt, cancelledAt))
				.doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"CLOSED | '2026-12-01 05:40:00' | NULL | NULL | NULL | ck_recruitment_purchase_times",
			"PURCHASING | NULL | NULL | NULL | NULL | ck_recruitment_purchase_times",
			"PURCHASING | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | NULL | NULL | ck_recruitment_purchase_times",
			"PURCHASE_CONFIRMED | '2026-12-01 05:40:00' | NULL | NULL | NULL | ck_recruitment_purchase_times",
			"PURCHASE_CONFIRMED | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | '2026-12-01 06:00:00' | NULL | ck_recruitment_purchase_times",
			"COMPLETED | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | NULL | NULL | ck_recruitment_purchase_times",
			"CANCELLED | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | NULL | '2026-12-01 06:00:00' | ck_recruitment_purchase_times",
			"PURCHASE_CONFIRMED | '2026-12-01 05:40:00' | '2026-12-01 05:39:59.999999' | NULL | NULL | ck_recruitment_purchase_time_order",
			"COMPLETED | '2026-12-01 05:40:00' | '2026-12-01 05:50:00' | '2026-12-01 05:49:59' | NULL | ck_recruitment_purchase_time_order" })
	void rejectsInconsistentPurchaseTimes(String status, String startedAt, String confirmedAt, String completedAt,
			String cancelledAt, String constraint) {
		String reason = status.equals("CANCELLED") ? "'사유'" : "NULL";
		assertThatThrownBy(() -> jdbcTemplate.update(insertSql(2, status, CLOSED, startedAt, confirmedAt, completedAt,
				cancelledAt, reason), hostId))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = { "NULL, false", "0, false", "1000000, false", "0, true", "1000000, true" })
	void acceptsRequestedAmountBoundaries(Integer amount, boolean recheck) {
		assertThatCode(() -> updateParticipation(amount, recheck)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = { "-1, false, ck_participation_requested_amount",
			"1000001, false, ck_participation_requested_amount", "NULL, true, ck_participation_amount_recheck" })
	void rejectsInvalidRequestedAmount(Integer amount, boolean recheck, String constraint) {
		assertThatThrownBy(() -> updateParticipation(amount, recheck)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	// 주문 수량은 3이다. 사유는 수량이 기록되고 주문 수량보다 적을 때만 둘 수 있다.
	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = { "NULL, NULL", "0, NULL", "0, 품절", "2, 품절", "3, NULL" })
	void acceptsActualQuantityAndReason(Integer actual, String reason) {
		assertThatCode(() -> updateItem(actual, reason)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = { "-1, NULL, ck_order_item_actual_quantity",
			"4, NULL, ck_order_item_actual_quantity", "3, 품절, ck_order_item_shortage_reason",
			"NULL, 품절, ck_order_item_shortage_reason" })
	void rejectsInvalidActualQuantityOrReason(Integer actual, String reason, String constraint) {
		assertThatThrownBy(() -> updateItem(actual, reason)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	// 사유는 VARCHAR(100)이다. 코드 포인트 수로 센다.
	@Test
	void limitsShortageReasonLength() {
		assertThatCode(() -> updateItem(0, "가".repeat(100))).doesNotThrowAnyException();
		assertThatThrownBy(() -> updateItem(0, "가".repeat(101))).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Data too long");
	}

	// 주문 수량을 실제 수량보다 줄이는 변경도 CHECK가 막는다.
	@Test
	void keepsActualQuantityWithinOrderedQuantity() {
		updateItem(3, null);

		assertThatThrownBy(() -> jdbcTemplate.update("UPDATE order_item SET quantity = 2 WHERE id = 100"))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint 'ck_order_item_actual_quantity' is violated");
	}

	private void updateParticipation(Integer amount, boolean recheck) {
		jdbcTemplate.update("UPDATE participation SET requested_amount = ?, amount_recheck_required = ? WHERE id = 10",
				amount, recheck);
	}

	private void updateItem(Integer actual, String reason) {
		jdbcTemplate.update("UPDATE order_item SET actual_quantity = ?, shortage_reason = ? WHERE id = 100", actual,
				reason);
	}

	private void insertRecruitment(long id, String status, String closedAt, String startedAt, String confirmedAt,
			String completedAt, String cancelledAt) {
		String reason = status.equals("CANCELLED") ? "'사유'" : "NULL";
		jdbcTemplate.update(insertSql(id, status, closedAt, startedAt, confirmedAt, completedAt, cancelledAt, reason),
				hostId);
	}

	private static String insertSql(long id, String status, String closedAt, String startedAt, String confirmedAt,
			String completedAt, String cancelledAt, String reason) {
		return "INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, expected_return_at, "
				+ "max_quantity, ordered_quantity, status, cancel_reason, closed_at, purchase_started_at, confirmed_at, "
				+ "completed_at, cancelled_at, created_at, updated_at) VALUES (" + id + ", ?, 1, '제목', '장소', "
				+ "'2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, '" + status + "', " + reason + ", " + closedAt
				+ ", " + startedAt + ", " + confirmedAt + ", " + completedAt + ", " + cancelledAt
				+ ", UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))";
	}

}
