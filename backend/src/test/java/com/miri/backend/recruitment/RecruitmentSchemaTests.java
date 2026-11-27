package com.miri.backend.recruitment;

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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;

/**
 * V4 마이그레이션의 제약조건을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class RecruitmentSchemaTests {

	private static final String INSERT = "INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
			+ "expected_return_at, max_quantity, ordered_quantity, status, cancel_reason, closed_at, cancelled_at, "
			+ "created_at, updated_at) VALUES (?, ?, ?, '제목', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', "
			+ "?, ?, ?, ?, ?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		fixture.cafes().cafe(1, "테스트카페", null, 0, true);
	}

	@Test
	void appliesV4Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		// 이후 마이그레이션이 추가되어도 깨지지 않도록 V4까지의 적용 순서만 확인한다.
		assertThat(versions).startsWith("1", "2", "3", "4");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "NULL", value = {
			"6 | 0 | OPEN | NULL | NULL | NULL",
			"1 | 1 | CLOSED | NULL | 2026-12-01 05:10:00 | NULL",
			"30 | 30 | PURCHASING | NULL | 2026-12-01 05:10:00 | NULL",
			"6 | 0 | CANCELLED | 사유 | NULL | 2026-12-01 05:10:00",
			"6 | 0 | CANCELLED | 사유 | 2026-12-01 05:30:00 | 2026-12-01 05:40:00" })
	void acceptsConsistentRows(int max, int ordered, String status, String reason, String closedAt, String cancelledAt) {
		assertThatCode(() -> insert(max, ordered, status, reason, closedAt, cancelledAt)).doesNotThrowAnyException();
	}

	// MySQL의 CHECK 위반(3819)은 Spring이 DataIntegrityViolationException으로 분류하지 않는다.
	@ParameterizedTest
	@CsvSource(delimiter = '|', nullValues = "NULL", value = {
			"0 | 0 | OPEN | NULL | NULL | NULL | ck_recruitment_max_quantity",
			"6 | 7 | OPEN | NULL | NULL | NULL | ck_recruitment_ordered_quantity",
			"6 | -1 | OPEN | NULL | NULL | NULL | ck_recruitment_ordered_quantity",
			"6 | 0 | OPEN | NULL | 2026-12-01 05:10:00 | NULL | ck_recruitment_closed_at",
			"6 | 0 | CLOSED | NULL | NULL | NULL | ck_recruitment_closed_at",
			"6 | 0 | COMPLETED | NULL | NULL | NULL | ck_recruitment_closed_at",
			"6 | 0 | CANCELLED | NULL | NULL | 2026-12-01 05:10:00 | ck_recruitment_cancellation",
			"6 | 0 | CANCELLED | 사유 | NULL | NULL | ck_recruitment_cancellation",
			"6 | 0 | OPEN | 사유 | NULL | NULL | ck_recruitment_cancellation" })
	void rejectsInconsistentRows(int max, int ordered, String status, String reason, String closedAt,
			String cancelledAt, String constraint) {
		assertThatThrownBy(() -> insert(max, ordered, status, reason, closedAt, cancelledAt))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	// 정의되지 않은 값과 소문자(utf8mb4_0900_bin)는 상태 CHECK와 마감 기록 CHECK를 함께 위반하며, MySQL은 그중 하나만 보고한다.
	@ParameterizedTest
	@CsvSource({ "DELETED", "open", "Open" })
	void rejectsUndefinedStatus(String status) {
		assertThatThrownBy(() -> insert(6, 0, status, null, null, null)).isInstanceOf(DataAccessException.class)
				.hasMessageMatching("(?s).*Check constraint 'ck_recruitment_(status|closed_at)' is violated.*");
	}

	@Test
	void rejectsMissingHostOrCafe() {
		assertThatThrownBy(() -> jdbcTemplate.update(INSERT.replace("(?, ?, ?,", "(1, 999, 1,"), 6, 0, "OPEN", null,
				null, null)).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("fk_recruitment_host");
		assertThatThrownBy(() -> jdbcTemplate.update(INSERT.replace("(?, ?, ?,", "(1, " + hostId + ", 999,"), 6, 0,
				"OPEN", null, null, null)).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("fk_recruitment_cafe");
	}

	@Test
	void restrictsDeletingReferencedHostAndCafe() {
		insert(6, 0, "OPEN", null, null, null);

		assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM member WHERE id = ?", hostId))
				.isInstanceOf(DataIntegrityViolationException.class);
		assertThatThrownBy(() -> jdbcTemplate.update("DELETE FROM cafe WHERE id = 1"))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void createsDesignedIndexes() {
		List<String> indexes = jdbcTemplate.queryForList("SELECT DISTINCT index_name FROM information_schema.statistics "
				+ "WHERE table_schema = DATABASE() AND table_name = 'recruitment'", String.class);

		assertThat(indexes).containsExactlyInAnyOrder("PRIMARY", "idx_recruitment_status_deadline",
				"idx_recruitment_host", "idx_recruitment_cafe");
	}

	private void insert(int max, int ordered, String status, String reason, String closedAt, String cancelledAt) {
		jdbcTemplate.update(INSERT, 1, hostId, 1, max, ordered, status, reason, closedAt, cancelledAt);
	}

}
