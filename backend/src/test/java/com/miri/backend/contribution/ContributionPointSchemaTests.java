package com.miri.backend.contribution;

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
 * V12 포인트 계정·원장의 MySQL 제약(feedback-improvement-design §5). 애플리케이션을 거치지 않고 SQL로 직접 넣어 DB가 최종 방어선인지
 * 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ContributionPointSchemaTests {

	private static final String NOW = "'2026-12-09 01:00:00'";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	private long memberId;

	private long reserveId;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, payment_required, status, created_at, updated_at) "
				+ "VALUES (1, ?, 1, '제목', '장소', '2026-12-09 01:30:00', '2026-12-09 02:00:00', 6, 0, TRUE, 'OPEN', "
				+ NOW + ", " + NOW + ")", hostId);
		account(hostId, 5);
		account(memberId, 4);
		insert(hostId, "'WELCOME:" + hostId + "', 'WELCOME', 5, NULL, NULL, NULL, NULL, NULL");
		insert(memberId, "'WELCOME:" + memberId + "', 'WELCOME', 5, NULL, NULL, NULL, NULL, NULL");
		insert(memberId, "'RESERVE:77', 'RESERVE', -1, NULL, 1, 77, '2026-12-16 01:00:00', NULL");
		reserveId = jdbcTemplate.queryForObject("SELECT id FROM point_ledger WHERE kind = 'RESERVE'", Long.class);
	}

	@Test
	void appliesV12MigrationWithLookupIndexes() {
		assertThat(jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class))
				.contains("12");
		List<String> columns = jdbcTemplate.queryForList("""
				SELECT column_name FROM information_schema.statistics
				WHERE table_schema = DATABASE() AND table_name = 'point_ledger' AND index_name = ?
				ORDER BY seq_in_index""", String.class, "idx_point_ledger_account_expiry");
		assertThat(columns).containsExactly("account_member_id", "kind", "expires_at", "id");
		assertThat(jdbcTemplate.queryForList("""
				SELECT column_name FROM information_schema.statistics
				WHERE table_schema = DATABASE() AND table_name = 'point_ledger' AND index_name = ?
				ORDER BY seq_in_index""", String.class, "idx_point_ledger_recruitment"))
				.containsExactly("recruitment_id", "kind");
	}

	@Test
	void rejectsNegativeBalanceAndUnknownMember() {
		assertViolates(() -> jdbcTemplate.update("UPDATE point_account SET available_points = -1 WHERE member_id = ?",
				memberId), "ck_point_account_available");
		assertViolates(() -> account(999_999L, 5), "fk_point_account_member");
	}

	// 한 예약에는 CAPTURE와 RETURN 중 하나만, EARN은 하나만 생긴다(작업 키 유일).
	@Test
	void allowsOneResolutionAndOneEarnPerReservation() {
		assertThatCode(() -> insert(memberId, resolution("CAPTURE", 0, "NULL"))).doesNotThrowAnyException();
		assertViolates(() -> insert(memberId, resolution("RETURN", 1, "'EXPIRED'")), "uk_point_ledger_operation");
		assertThatCode(() -> insert(hostId, "'EARN:" + reserveId + "', 'EARN', 1, " + reserveId
				+ ", NULL, NULL, NULL, NULL")).doesNotThrowAnyException();
		assertViolates(() -> insert(hostId, "'EARN:" + reserveId + "', 'EARN', 1, " + reserveId
				+ ", NULL, NULL, NULL, NULL"), "uk_point_ledger_operation");
		// 같은 참여 PK로 두 번 예약할 수 없다.
		assertViolates(() -> insert(memberId, "'RESERVE:77', 'RESERVE', -1, NULL, 1, 77, '2026-12-16 01:00:00', NULL"),
				"uk_point_ledger_operation");
	}

	// 종류별 부호·원본 연결·만료·사유·작업 키가 맞지 않으면 거부한다.
	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"'WELCOME:{m}', 'WELCOME', 4, NULL, NULL, NULL, NULL, NULL",
			"'WELCOME:1', 'WELCOME', 5, NULL, NULL, NULL, NULL, NULL",
			"'RESERVE:78', 'RESERVE', -2, NULL, 1, 78, '2026-12-16 01:00:00', NULL",
			"'RESERVE:78', 'RESERVE', -1, NULL, 1, 78, NULL, NULL",
			"'RESERVE:78', 'RESERVE', -1, NULL, NULL, 78, '2026-12-16 01:00:00', NULL",
			"'RESERVE:79', 'RESERVE', -1, NULL, 1, 78, '2026-12-16 01:00:00', NULL",
			"'RESOLVE:{r}', 'CAPTURE', 1, {r}, NULL, NULL, NULL, NULL",
			"'RESOLVE:{r}', 'CAPTURE', 0, {r}, NULL, NULL, NULL, 'EXPIRED'",
			"'RESOLVE:{r}', 'RETURN', 1, {r}, NULL, NULL, NULL, NULL",
			"'RESOLVE:{r}', 'RETURN', 1, {r}, 1, NULL, NULL, 'EXPIRED'",
			"'RESOLVE:{r}', 'RETURN', 1, NULL, NULL, NULL, NULL, 'EXPIRED'",
			"'RESOLVE:0', 'RETURN', 1, {r}, NULL, NULL, NULL, 'EXPIRED'",
			"'EARN:{r}', 'EARN', 2, {r}, NULL, NULL, NULL, NULL",
			"'RESOLVE:{r}', 'EARN', 1, {r}, NULL, NULL, NULL, NULL" })
	void rejectsMalformedLedgerRows(String row) {
		assertViolates(() -> insert(memberId, row.replace("{m}", Long.toString(memberId))
				.replace("{r}", Long.toString(reserveId))), "ck_point_ledger_shape");
	}

	@Test
	void rejectsUnknownKindReasonAndDanglingReferences() {
		assertViolates(() -> insert(memberId, "'BONUS:1', 'BONUS', 1, NULL, NULL, NULL, NULL, NULL"),
				"ck_point_ledger_kind");
		assertViolates(() -> insert(memberId, resolution("RETURN", 1, "'REFUNDED'")), "ck_point_ledger_reason");
		assertViolates(() -> insert(memberId, "'RESOLVE:999999', 'RETURN', 1, 999999, NULL, NULL, NULL, 'EXPIRED'"),
				"fk_point_ledger_source");
		assertViolates(() -> insert(memberId, "'RESERVE:80', 'RESERVE', -1, NULL, 999, 80, '2026-12-16 01:00:00', NULL"),
				"fk_point_ledger_recruitment");
		assertViolates(() -> insert(999_999L, "'WELCOME:999999', 'WELCOME', 5, NULL, NULL, NULL, NULL, NULL"),
				"fk_point_ledger_account");
	}

	// 원장이 가리키는 예약은 지울 수 없다(INSERT 전용 원장의 참조 보존).
	@Test
	void protectsReferencedReservation() {
		insert(memberId, resolution("CAPTURE", 0, "NULL"));

		assertViolates(() -> jdbcTemplate.update("DELETE FROM point_ledger WHERE id = ?", reserveId),
				"fk_point_ledger_source");
	}

	private String resolution(String kind, int delta, String reason) {
		return "'RESOLVE:" + reserveId + "', '" + kind + "', " + delta + ", " + reserveId + ", NULL, NULL, NULL, "
				+ reason;
	}

	private void account(long member, long points) {
		jdbcTemplate.update("INSERT INTO point_account (member_id, available_points, created_at, updated_at) "
				+ "VALUES (?, ?, " + NOW + ", " + NOW + ")", member, points);
	}

	/** 값 순서: operation_key, kind, delta, source_reserve_id, recruitment_id, participation_id, expires_at, reason. */
	private void insert(long account, String values) {
		jdbcTemplate.update("INSERT INTO point_ledger (account_member_id, operation_key, kind, delta, "
				+ "source_reserve_id, recruitment_id, participation_id, expires_at, reason, created_at) VALUES (?, "
				+ values + ", " + NOW + ")", account);
	}

	private static void assertViolates(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String constraint) {
		assertThatThrownBy(call).isInstanceOf(DataAccessException.class).hasMessageContaining(constraint);
	}

}
