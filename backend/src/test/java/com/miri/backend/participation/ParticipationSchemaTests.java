package com.miri.backend.participation;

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
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V5 마이그레이션의 제약조건을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ParticipationSchemaTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private long hostId;

	private long memberId;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, status, created_at, updated_at) VALUES "
				+ "(1, ?, 1, '제목', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, 'OPEN', "
				+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", hostId);
		jdbcTemplate.update("INSERT INTO participation (id, recruitment_id, member_id, created_at, updated_at) "
				+ "VALUES (10, 1, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", memberId);
		insertItem(100, 100, 1500, 2000, 1);
		jdbcTemplate.update("INSERT INTO order_item_option VALUES (100, 5001, '온도', 'ICE', 500)");
	}

	@Test
	void appliesV5Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		assertThat(versions).startsWith("1", "2", "3", "4", "5");
	}

	@Test
	void allowsOneParticipationPerMember() {
		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO participation (recruitment_id, member_id, "
				+ "created_at, updated_at) VALUES (1, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", memberId))
				.isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("uk_participation_recruitment_member");
		assertThatCode(() -> jdbcTemplate.update("INSERT INTO participation (recruitment_id, member_id, "
				+ "created_at, updated_at) VALUES (1, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", hostId))
				.doesNotThrowAnyException();
	}

	@Test
	void rejectsSameOptionTwiceInItem() {
		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO order_item_option VALUES (100, 5001, '온도', 'ICE', 500)"))
				.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("PRIMARY");
	}

	// MySQL의 CHECK 위반(3819)은 Spring이 DataIntegrityViolationException으로 분류하지 않는다.
	@ParameterizedTest
	@CsvSource({ "1500, 1500, 0, ck_order_item_quantity", "-1, 0, 1, ck_order_item_price",
			"1500, 1499, 1, ck_order_item_price" })
	void rejectsInvalidItemValues(int basePrice, int unitPrice, int quantity, String constraint) {
		assertThatThrownBy(() -> insertItem(101, 101, basePrice, unitPrice, quantity))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	@Test
	void acceptsItemBoundaries() {
		assertThatCode(() -> insertItem(101, 101, 0, 0, 1)).doesNotThrowAnyException();
	}

	@Test
	void rejectsNegativeOptionPrice() {
		assertThatThrownBy(() -> jdbcTemplate.update("INSERT INTO order_item_option VALUES (100, 5010, '샷', '1샷', -1)"))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint 'ck_order_item_option_extra_price' is violated");
	}

	@Test
	void rejectsMissingReferences() {
		assertForeignKey(() -> jdbcTemplate.update("INSERT INTO participation (recruitment_id, member_id, created_at, "
				+ "updated_at) VALUES (999, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", hostId));
		assertForeignKey(() -> insertItem(101, 999, 1000, 1000, 1));
		assertForeignKey(() -> jdbcTemplate.update("INSERT INTO order_item_option VALUES (100, 9999, 'g', 'o', 0)"));
	}

	@Test
	void restrictsDeletingReferencedRows() {
		assertForeignKey(() -> jdbcTemplate.update("DELETE FROM participation WHERE id = 10"));
		assertForeignKey(() -> jdbcTemplate.update("DELETE FROM order_item WHERE id = 100"));
		assertForeignKey(() -> jdbcTemplate.update("DELETE FROM recruitment WHERE id = 1"));
		assertForeignKey(() -> jdbcTemplate.update("DELETE FROM menu WHERE id = 100"));
		assertForeignKey(() -> jdbcTemplate.update("DELETE FROM menu_option WHERE id = 5001"));
	}

	@ParameterizedTest
	@CsvSource({ "participation, PRIMARY;uk_participation_recruitment_member;idx_participation_member",
			"order_item, PRIMARY;idx_order_item_participation;idx_order_item_menu",
			"order_item_option, PRIMARY;idx_order_item_option_menu_option" })
	void createsDesignedIndexes(String table, String expected) {
		List<String> indexes = jdbcTemplate.queryForList("SELECT DISTINCT index_name FROM information_schema.statistics "
				+ "WHERE table_schema = DATABASE() AND table_name = ?", String.class, table);

		assertThat(indexes).containsExactlyInAnyOrder(expected.split(";"));
	}

	private void insertItem(long id, long menuId, int basePrice, int unitPrice, int quantity) {
		jdbcTemplate.update("INSERT INTO order_item (id, participation_id, menu_id, menu_name, base_price, unit_price, "
				+ "quantity, created_at, updated_at) VALUES (?, 10, ?, '메뉴', ?, ?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))",
				id, menuId, basePrice, unitPrice, quantity);
	}

	private static void assertForeignKey(Runnable statement) {
		assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("foreign key constraint fails");
	}

}
