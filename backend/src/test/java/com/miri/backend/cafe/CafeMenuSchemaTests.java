package com.miri.backend.cafe;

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
 * V3 마이그레이션의 제약조건을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class CafeMenuSchemaTests {

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private CafeMenuFixture fixture;

	@BeforeEach
	void setUp() {
		fixture = new CafeMenuFixture(jdbcTemplate);
		fixture.cafe(1, "테스트카페", null, 0, true);
		fixture.category(10, 1, "커피", 0, true);
		fixture.menu(100, 10, "아메리카노", 1500, 0, true);
		fixture.group(1000, 100, "온도", 1, 1, 0);
		fixture.option(5000, 1000, "HOT", 0, true, 0, true);
	}

	@Test
	void appliesV3Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		// 이후 마이그레이션이 추가되어도 깨지지 않도록 V3까지의 적용 순서만 확인한다.
		assertThat(versions).startsWith("1", "2", "3");
	}

	// MySQL의 CHECK 위반(3819, SQLSTATE HY000)은 Spring이 DataIntegrityViolationException으로 분류하지 않는다.
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"UPDATE menu SET base_price = -1 WHERE id = 100 | ck_menu_base_price",
			"UPDATE menu_option SET extra_price = -1 WHERE id = 5000 | ck_menu_option_extra_price",
			"UPDATE menu_option_group SET min_select = -1 WHERE id = 1000 | ck_menu_option_group_select",
			"UPDATE menu_option_group SET max_select = 0, min_select = 0 WHERE id = 1000 | ck_menu_option_group_select",
			"UPDATE menu_option_group SET min_select = 2, max_select = 1 WHERE id = 1000 | ck_menu_option_group_select" })
	void rejectsValuesViolatingCheckConstraints(String sql, String constraint) {
		assertThatThrownBy(() -> jdbcTemplate.update(sql)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	@Test
	void acceptsCheckBoundaries() {
		assertThatCode(() -> {
			jdbcTemplate.update("UPDATE menu SET base_price = 0 WHERE id = 100");
			jdbcTemplate.update("UPDATE menu_option SET extra_price = 0 WHERE id = 5000");
			jdbcTemplate.update("UPDATE menu_option_group SET min_select = 0, max_select = 1 WHERE id = 1000");
			jdbcTemplate.update("UPDATE menu_option_group SET min_select = 3, max_select = 3 WHERE id = 1000");
		}).doesNotThrowAnyException();
	}

	@Test
	void rejectsDuplicateNamesWithinSameParentIgnoringCase() {
		assertDuplicate(() -> fixture.cafe(2, "테스트카페", null, 0, true));
		assertDuplicate(() -> fixture.category(11, 1, "커피", 0, false));
		assertDuplicate(() -> fixture.menu(101, 10, "아메리카노", 2000, 0, false));
		assertDuplicate(() -> fixture.group(1001, 100, "온도", 0, 1, 0));
		assertDuplicate(() -> fixture.option(5001, 1000, "hot", 0, false, 0, true));
	}

	@Test
	void allowsSameNamesUnderDifferentParents() {
		fixture.cafe(2, "다른카페", null, 0, true);
		fixture.category(20, 2, "커피", 0, true);
		fixture.menu(200, 20, "아메리카노", 1500, 0, true);
		fixture.group(2000, 200, "온도", 1, 1, 0);

		assertThatCode(() -> fixture.option(6000, 2000, "HOT", 0, true, 0, true)).doesNotThrowAnyException();
	}

	@Test
	void rejectsMissingParents() {
		assertForeignKeyViolation(() -> fixture.category(11, 999, "없는 카페", 0, true));
		assertForeignKeyViolation(() -> fixture.menu(101, 999, "없는 카테고리", 0, 0, true));
		assertForeignKeyViolation(() -> fixture.group(1001, 999, "없는 메뉴", 0, 1, 0));
		assertForeignKeyViolation(() -> fixture.option(5001, 999, "없는 그룹", 0, false, 0, true));
	}

	@Test
	void restrictsDeletingReferencedParents() {
		assertForeignKeyViolation(() -> jdbcTemplate.update("DELETE FROM cafe WHERE id = 1"));
		assertForeignKeyViolation(() -> jdbcTemplate.update("DELETE FROM menu_category WHERE id = 10"));
		assertForeignKeyViolation(() -> jdbcTemplate.update("DELETE FROM menu WHERE id = 100"));
		assertForeignKeyViolation(() -> jdbcTemplate.update("DELETE FROM menu_option_group WHERE id = 1000"));
	}

	@ParameterizedTest
	@CsvSource({
			"cafe, PRIMARY;uk_cafe_name",
			"menu_category, PRIMARY;uk_menu_category_cafe_name",
			"menu, PRIMARY;uk_menu_category_id_name",
			"menu_option_group, PRIMARY;uk_menu_option_group_menu_name",
			"menu_option, PRIMARY;uk_menu_option_group_id_name" })
	void reusesUniqueIndexesForForeignKeys(String table, String expectedIndexes) {
		List<String> indexes = jdbcTemplate.queryForList(
				"SELECT DISTINCT index_name FROM information_schema.statistics "
						+ "WHERE table_schema = DATABASE() AND table_name = ? ORDER BY index_name",
				String.class, table);

		assertThat(indexes).containsExactlyInAnyOrder(expectedIndexes.split(";"));
	}

	private static void assertDuplicate(Runnable insert) {
		assertThatThrownBy(insert::run).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("Duplicate entry");
	}

	private static void assertForeignKeyViolation(Runnable statement) {
		assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class)
				.hasMessageContaining("foreign key constraint fails");
	}

}
