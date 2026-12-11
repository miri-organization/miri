package com.miri.backend.cafe;

import static com.miri.backend.cafe.RealCafeMenuData.CHECK;
import static com.miri.backend.cafe.RealCafeMenuData.INITIAL_LOAD;
import static com.miri.backend.cafe.RealCafeMenuData.SAMPLE;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.RealCafeMenuCatalog.Group;
import com.miri.backend.cafe.RealCafeMenuCatalog.Menu;
import com.miri.backend.cafe.RealCafeMenuCatalog.Option;
import com.miri.backend.cafe.RealCafeMenuCatalog.Sale;
import com.miri.backend.cafe.RealCafeMenuExpectation.Combination;

/**
 * 카페·메뉴 실데이터 등록 SQL(backend/sql/cafe-menu-data/changes/0001-initial-load.sql)을 Flyway V1~V8, V10을 적용한
 * MySQL 8.4 컨테이너에 개발자와 같은 방식(컨테이너 안의 mysql 클라이언트)으로 적재해 확인한다.
 *
 * <p>기대값은 {@link RealCafeMenuExpectation}이 원본 시트와 승인 범위에서 따로 만든다. 클라이언트가 별도 연결에서
 * 커밋하므로 테스트 트랜잭션을 쓰지 않고 매번 데이터를 지운다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RealCafeMenuDataTests {

	private static final List<String> TABLES = List.of("cafe", "menu_category", "menu", "menu_option_group",
			"menu_option");

	private static RealCafeMenuExpectation expected;

	@Autowired
	private MySQLContainer mysql;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private CafeMenuFixture fixture;

	@BeforeAll
	static void loadExpectation() throws IOException {
		expected = RealCafeMenuExpectation.load();
	}

	@BeforeEach
	void setUp() {
		fixture = new CafeMenuFixture(jdbcTemplate);
		fixture.deleteAll();
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 기대값 자체가 승인된 수량과 같은지 먼저 확인한다(원본 시트 → 승인 범위).
	@Test
	void independentExpectationMatchesApprovedScope() {
		assertThat(expected.prices).hasSize(RealCafeMenuExpectation.COMBINATION_COUNT);
		assertThat(expected.duplicatedSourceRows).isZero();
		assertThat(expected.categoryCount).isEqualTo(RealCafeMenuExpectation.CATEGORY_COUNT);
		assertThat(expected.menuCount).isEqualTo(RealCafeMenuExpectation.MENU_COUNT);
		assertThat(expected.groupCount).isEqualTo(RealCafeMenuExpectation.GROUP_COUNT);
		assertThat(expected.optionCount).isEqualTo(RealCafeMenuExpectation.OPTION_COUNT);
		assertThat(expected.reverifyPriceIds).hasSize(RealCafeMenuExpectation.REVERIFY_COUNT);
	}

	@Test
	void loadsApprovedDataAfterFlywayMigrations() throws Exception {
		assertThat(jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank", String.class))
				.containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "12", "13", "14", "15");

		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(count("cafe")).isEqualTo(RealCafeMenuExpectation.CAFE_COUNT);
		assertThat(count("menu_category")).isEqualTo(RealCafeMenuExpectation.CATEGORY_COUNT);
		assertThat(count("menu")).isEqualTo(RealCafeMenuExpectation.MENU_COUNT);
		assertThat(count("menu_option_group")).isEqualTo(RealCafeMenuExpectation.GROUP_COUNT);
		assertThat(count("menu_option")).isEqualTo(RealCafeMenuExpectation.OPTION_COUNT);
		assertThat(jdbcTemplate.queryForList("SELECT name, address FROM cafe ORDER BY display_order, id"))
				.extracting(row -> row.get("name") + " | " + row.get("address"))
				.containsExactlyInAnyOrderElementsOf(RealCafeMenuExpectation.CAFES.values().stream()
						.map(cafe -> cafe.name() + " | " + cafe.address()).toList());
		for (String table : TABLES) {
			String active = table.equals("menu_option_group") ? "TRUE" : "is_active";
			assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE NOT " + active,
					Integer.class)).as(table).isZero();
		}
		Map<String, Integer> menusPerCafe = new HashMap<>();
		RealCafeMenuCatalog.menus(jdbcTemplate).forEach(menu -> menusPerCafe.merge(menu.cafe(), 1, Integer::sum));
		assertThat(menusPerCafe).isEqualTo(expected.menusPerCafe);
	}

	// 적재가 성공했다는 것은 DB가 PK, FK, UNIQUE, CHECK를 검사하고 통과시켰다는 뜻이다.
	// 여기서는 같은 규칙을 데이터로 다시 확인하고, 고정 ID 범위와 정합성 점검 SQL을 확인한다.
	@Test
	void satisfiesConstraintsIdRangesAndIntegrityChecks() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(jdbcTemplate.queryForList("""
				SELECT 'category' AS kind, c.id FROM menu_category c LEFT JOIN cafe f ON f.id = c.cafe_id WHERE f.id IS NULL
				UNION ALL SELECT 'menu', m.id FROM menu m LEFT JOIN menu_category c ON c.id = m.category_id WHERE c.id IS NULL
				UNION ALL SELECT 'group', g.id FROM menu_option_group g LEFT JOIN menu m ON m.id = g.menu_id WHERE m.id IS NULL
				UNION ALL SELECT 'option', o.id FROM menu_option o LEFT JOIN menu_option_group g ON g.id = o.group_id
				  WHERE g.id IS NULL
				""")).as("FK").isEmpty();
		assertThat(jdbcTemplate.queryForList("""
				SELECT 'category', cafe_id, LOWER(name) FROM menu_category GROUP BY cafe_id, LOWER(name) HAVING COUNT(*) > 1
				UNION ALL SELECT 'menu', category_id, LOWER(name) FROM menu GROUP BY category_id, LOWER(name)
				  HAVING COUNT(*) > 1
				UNION ALL SELECT 'group', menu_id, LOWER(name) FROM menu_option_group GROUP BY menu_id, LOWER(name)
				  HAVING COUNT(*) > 1
				UNION ALL SELECT 'option', group_id, LOWER(name) FROM menu_option GROUP BY group_id, LOWER(name)
				  HAVING COUNT(*) > 1
				""")).as("UNIQUE").isEmpty();
		assertThat(jdbcTemplate.queryForObject("""
				SELECT (SELECT COUNT(*) FROM menu WHERE base_price < 0)
				     + (SELECT COUNT(*) FROM menu_option WHERE extra_price < 0)
				     + (SELECT COUNT(*) FROM menu_option_group
				        WHERE NOT (min_select >= 0 AND max_select >= 1 AND min_select <= max_select))
				""", Integer.class)).as("CHECK").isZero();
		// 지점 n의 고정 ID 범위 (cafe-menu-schema.md 8.3). 샘플 전용 범위(900000 이상)와 겹치지 않는다.
		assertThat(jdbcTemplate.queryForObject("""
				SELECT (SELECT COUNT(*) FROM cafe WHERE id NOT IN (1, 2, 3))
				     + (SELECT COUNT(*) FROM menu_category WHERE id NOT BETWEEN cafe_id * 1000 + 1 AND cafe_id * 1000 + 99)
				     + (SELECT COUNT(*) FROM menu m JOIN menu_category c ON c.id = m.category_id
				        WHERE m.id NOT BETWEEN c.cafe_id * 1000 + 101 AND c.cafe_id * 1000 + 999)
				     + (SELECT COUNT(*) FROM menu_option_group g JOIN menu m ON m.id = g.menu_id
				        JOIN menu_category c ON c.id = m.category_id
				        WHERE g.id NOT BETWEEN c.cafe_id * 10000 + 1001 AND c.cafe_id * 10000 + 9999)
				     + (SELECT COUNT(*) FROM menu_option o JOIN menu_option_group g ON g.id = o.group_id
				        JOIN menu m ON m.id = g.menu_id JOIN menu_category c ON c.id = m.category_id
				        WHERE o.id NOT BETWEEN c.cafe_id * 100000 + 10001 AND c.cafe_id * 100000 + 99999)
				""", Integer.class)).as("ID 범위").isZero();
		for (String check : checks()) {
			assertThat(jdbcTemplate.queryForList(check)).as(check).isEmpty();
		}
	}

	@Test
	void registersEverySourceSaleCombinationWithSamePrice() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		List<Sale> sales = RealCafeMenuCatalog.sales(jdbcTemplate);
		Map<Combination, List<Sale>> byCombination = sales.stream()
				.collect(Collectors.groupingBy(Sale::combination));
		Map<Combination, Integer> actual = new HashMap<>();
		byCombination.forEach((combination, same) -> actual.put(combination, same.getFirst().price()));
		List<Combination> duplicates = byCombination.entrySet().stream()
				.filter(entry -> entry.getValue().size() > 1).map(Map.Entry::getKey).toList();

		Set<Combination> missing = new HashSet<>(expected.prices.keySet());
		missing.removeAll(actual.keySet());
		Set<Combination> unexpected = new HashSet<>(actual.keySet());
		unexpected.removeAll(expected.prices.keySet());
		List<String> wrongPrices = expected.prices.entrySet().stream()
				.filter(entry -> actual.containsKey(entry.getKey()))
				.filter(entry -> !actual.get(entry.getKey()).equals(entry.getValue()))
				.map(entry -> entry.getKey() + " 기대 " + entry.getValue() + ", DB " + actual.get(entry.getKey()))
				.toList();

		assertThat(missing).as("원본에 있으나 DB에 없는 판매 조합").isEmpty();
		assertThat(unexpected).as("원본에 없는 판매 조합").isEmpty();
		assertThat(wrongPrices).as("가격 불일치").isEmpty();
		assertThat(duplicates).as("중복 판매 조합").isEmpty();
		assertThat(sales).hasSize(RealCafeMenuExpectation.COMBINATION_COUNT);
	}

	@Test
	void keepsOptionDefaultsAndSelectionRulesConsistent() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		Map<Long, Integer> cheapestByMenu = new HashMap<>();
		RealCafeMenuCatalog.sales(jdbcTemplate)
				.forEach(sale -> cheapestByMenu.merge(sale.menuId(), sale.price(), Math::min));
		for (Menu menu : RealCafeMenuCatalog.menus(jdbcTemplate)) {
			int defaultPrice = menu.basePrice();
			for (Group group : menu.groups()) {
				assertThat(group.name()).as(menu.name())
						.isIn(RealCafeMenuExpectation.TEMPERATURE_GROUP, RealCafeMenuExpectation.SIZE_GROUP);
				// 온도와 사이즈는 하나를 반드시 고르는 필수 단일 선택이다.
				assertThat(List.of(group.minSelect(), group.maxSelect())).as(menu.name()).containsExactly(1, 1);
				assertThat(group.options()).as(menu.name()).isNotEmpty();
				List<Option> defaults = group.options().stream().filter(Option::isDefault).toList();
				assertThat(defaults).as(menu.name() + " " + group.name()).hasSize(1);
				Option defaultOption = defaults.getFirst();
				defaultPrice += defaultOption.extraPrice();
				// 기본 가격은 가장 싼 조합이므로 그룹마다 추가 가격 0인 옵션이 있다.
				assertThat(group.options()).extracting(Option::extraPrice).as(menu.name()).contains(0);
				List<String> names = group.options().stream().map(Option::name).toList();
				if (group.name().equals(RealCafeMenuExpectation.SIZE_GROUP) && names.contains("Tall")) {
					assertThat(defaultOption.name()).as(menu.name()).isEqualTo("Tall");
				}
				else {
					assertThat(defaultOption.extraPrice()).as(menu.name() + " " + group.name()).isZero();
				}
			}
			assertThat(menu.basePrice()).as(menu.name() + " 기본 가격 = 가장 싼 조합")
					.isEqualTo(cheapestByMenu.get(menu.id()));
			assertThat(defaultPrice).as(menu.name()).isGreaterThanOrEqualTo(menu.basePrice());
		}
	}

	@Test
	void splitsTwelveStarbucksMenusAndExcludesUnapprovedData() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM menu WHERE name LIKE ?", Integer.class,
				"%" + RealCafeMenuExpectation.EXCLUDED_MENU_NAME + "%")).isZero();
		// 잠정 추가 옵션(샷·시럽·우유·휘핑·펄)과 스타벅스 원두 옵션은 등록하지 않았다.
		assertThat(jdbcTemplate.queryForList("SELECT DISTINCT name FROM menu_option_group ORDER BY name", String.class))
				.containsExactly(RealCafeMenuExpectation.SIZE_GROUP, RealCafeMenuExpectation.TEMPERATURE_GROUP);
		assertThat(jdbcTemplate.queryForList("SELECT DISTINCT name FROM menu_option", String.class))
				.containsExactlyInAnyOrder("HOT", "ICE", "Short", "Tall", "Grande", "Venti", "Solo", "Doppio");

		Map<String, Menu> starbucks = RealCafeMenuCatalog.menus(jdbcTemplate).stream()
				.filter(menu -> menu.cafe().equals("스타벅스 가천대학교점"))
				.collect(Collectors.toMap(Menu::name, Function.identity()));
		assertThat(expected.splitMenuNames).hasSize(RealCafeMenuExpectation.SPLIT_MENUS.size());
		for (String name : expected.splitMenuNames) {
			assertThat(starbucks).as(name).doesNotContainKey(name);
			Menu hot = starbucks.get(RealCafeMenuExpectation.splitName(name, "HOT"));
			Menu ice = starbucks.get(RealCafeMenuExpectation.splitName(name, "ICE"));
			assertThat(hot).as(name).isNotNull();
			assertThat(ice).as(name).isNotNull();
			assertThat(hot.category()).isEqualTo(ice.category());
			// 나눈 메뉴는 고정 온도 옵션 하나와 그 온도에서 파는 사이즈만 가진다. ICE에는 Short가 없다.
			assertThat(optionNames(hot)).containsExactly("HOT", "Short", "Tall", "Grande", "Venti");
			assertThat(optionNames(ice)).containsExactly("ICE", "Tall", "Grande", "Venti");
		}
	}

	// 매핑 파일(원본 ID ↔ DB ID)이 실제로 적재된 행과 원본 가격을 가리키는지 확인한다.
	// 판매 조합(온도 × 사이즈)은 0001만 적재한 상태에서, 그룹·옵션 매핑은 모든 변경분(0002 추가 옵션 포함)을 적용한 뒤 확인한다.
	@Test
	void mappingFilesPointToLoadedRowsAndSourcePrices() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		for (Map<String, String> row : mapping("cafe.csv")) {
			assertThat(jdbcTemplate.queryForObject("SELECT name FROM cafe WHERE id = ?", String.class,
					Long.parseLong(row.get("cafe_id")))).isEqualTo(row.get("name"))
					.isEqualTo(RealCafeMenuExpectation.CAFES.get(row.get("source_cafe_id")).name());
		}
		assertMappingRows("menu_category.csv", "category_id", "SELECT cafe_id, name FROM menu_category WHERE id = ?",
				"cafe_id", "name");
		assertMappingRows("menu.csv", "menu_id", "SELECT category_id, name, base_price FROM menu WHERE id = ?",
				"category_id", "name", "base_price");
		assertThat(mapping("menu.csv")).filteredOn(row -> !row.get("split_temperature").isEmpty())
				.extracting(row -> row.get("source_menu_id")).hasSize(24)
				.containsOnly(RealCafeMenuExpectation.SPLIT_MENUS.toArray(String[]::new));

		// 판매 조합 매핑: 원본 가격 ID마다 매핑의 가격 값, 원본 가격, DB의 메뉴·옵션으로 계산한 가격이 모두 같다.
		List<Map<String, String>> combinations = mapping("sale_combination.csv");
		assertThat(combinations).extracting(row -> row.get("source_price_id"))
				.containsExactlyInAnyOrderElementsOf(expected.byPriceId.keySet());
		assertThat(saleCombinationProblems(combinations)).isEmpty();
		// 공식 앱·매장 확인 기록이 아닌 가격 68개를 재검증 대상으로 기록했다.
		assertThat(combinations).filteredOn(row -> row.get("needs_reverification").equals("Y"))
				.extracting(row -> row.get("source_price_id"))
				.containsExactlyInAnyOrderElementsOf(expected.reverifyPriceIds);

		assertSucceeded(RealCafeMenuData.run(mysql, RealCafeMenuData.CUSTOM_OPTIONS));
		assertMappingRows("menu_option_group.csv", "group_id",
				"SELECT menu_id, name, min_select, max_select, display_order FROM menu_option_group WHERE id = ?",
				"menu_id", "name", "min_select", "max_select", "display_order");
		assertMappingRows("menu_option.csv", "option_id", "SELECT group_id, name, extra_price FROM menu_option WHERE id = ?",
				"group_id", "name", "extra_price");
	}

	// 매핑의 가격 값만 1원 바꿔도 위 검증이 잡아야 한다(Codex 실험 재현).
	@Test
	void detectsOneWonChangeInSaleCombinationMapping() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		List<Map<String, String>> combinations = mapping("sale_combination.csv").stream()
				.map(row -> (Map<String, String>) new HashMap<>(row)).toList();
		Map<String, String> changed = combinations.get(450);
		changed.put("price", Integer.toString(Integer.parseInt(changed.get("price")) + 1));

		assertThat(saleCombinationProblems(combinations)).singleElement().asString()
				.contains(changed.get("source_price_id"));
	}

	/**
	 * 같은 ID의 기존 행이 표시값만 다르면(대소문자, 악센트, 전각, 한글 자모 분해, 뒤 공백, NULL) 같은 행으로 보고
	 * 건너뛰지 않고 충돌로 중단해 전체를 롤백한다. 열의 Collation(utf8mb4_0900_ai_ci)은 이 중 여러 차이를 같은
	 * 값으로 보므로, 등록 SQL이 문자열을 바이트로 비교해야 한다. {@code sameUnderCollation}은 이 Collation이
	 * 두 값을 같다고 보는지(이전 등록 SQL이 놓쳤을 경우인지)다.
	 */
	@ParameterizedTest(name = "{0}")
	@MethodSource("displayVariants")
	void treatsRowWithDifferentDisplayValueAsConflict(String label, String table, String column, String original,
			String variant, boolean sameUnderCollation) throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		long id = jdbcTemplate.queryForObject("SELECT MIN(id) FROM " + table + " WHERE " + column + " = ?",
				Long.class, original);
		assertThat(jdbcTemplate.queryForObject("SELECT CAST(" + column + " AS BINARY) = CAST(? AS BINARY) FROM "
				+ table + " WHERE id = ?", Boolean.class, original, id)).isTrue();
		jdbcTemplate.update("UPDATE " + table + " SET " + column + " = ? WHERE id = ?", variant, id);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id = ? AND " + column
				+ " = ?", Integer.class, id, original)).as("Collation 비교").isEqualTo(sameUnderCollation ? 1 : 0);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(before);
		assertThat(jdbcTemplate.queryForObject("SELECT " + column + " FROM " + table + " WHERE id = ?", String.class,
				id)).isEqualTo(variant);
	}

	static Stream<Arguments> displayVariants() {
		String hot = "카페 아메리카노 (HOT)";
		return Stream.of(
				Arguments.of("옵션 ICE → ice (Codex 재현)", "menu_option", "name", "ICE", "ice", true),
				Arguments.of("메뉴 대소문자", "menu", "name", hot, "카페 아메리카노 (hot)", true),
				Arguments.of("지점 대소문자", "cafe", "name", "메가MGC커피 가천대역점", "메가mgc커피 가천대역점", true),
				Arguments.of("옵션 악센트", "menu_option", "name", "Venti", "Ventí", true),
				Arguments.of("옵션 전각 문자", "menu_option", "name", "Tall", "Ｔａｌｌ", true),
				Arguments.of("메뉴 한글 자모 분해(NFD)", "menu", "name", hot, Normalizer.normalize(hot, Normalizer.Form.NFD),
						true),
				Arguments.of("카테고리 뒤 공백", "menu_category", "name", "커피", "커피 ", false),
				Arguments.of("주소 전각 숫자", "cafe", "address", "경기도 성남시 수정구 성남대로 1342",
						"경기도 성남시 수정구 성남대로 １３４２", true),
				Arguments.of("주소 NULL", "cafe", "address", "경기도 성남시 수정구 성남대로 1330", null, false));
	}

	@Test
	void reloadingSameSqlChangesNothing() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		Map<String, List<Map<String, Object>>> loaded = snapshot();

		ExecResult again = RealCafeMenuData.run(mysql, INITIAL_LOAD);

		assertSucceeded(again);
		assertThat(snapshot()).isEqualTo(loaded);
	}

	@Test
	void stopsWithoutChangesWhenCafeNameIsTakenByAnotherId() throws Exception {
		fixture.cafe(7, "스타벅스 가천대학교점", null, 0, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(before);
	}

	// 마지막 INSERT(menu_option)에서 충돌하므로 앞에서 넣은 카페, 카테고리, 메뉴, 그룹이 모두 롤백되어야 한다.
	@Test
	void rollsBackEverythingWhenLastStatementConflicts() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, SAMPLE));
		long sampleGroup = jdbcTemplate.queryForObject("SELECT MIN(id) FROM menu_option_group", Long.class);
		// 실데이터가 마지막 INSERT에서 쓰는 옵션 ID를 샘플 그룹의 다른 옵션이 차지하고 있다.
		fixture.option(310001, sampleGroup, "충돌 옵션", 0, false, 99, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(before);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM cafe WHERE id < 900000", Integer.class)).isZero();
	}

	// 적재 후 행을 직접 바꿨다면 같은 SQL을 다시 실행해도 되돌리지 않고 중단한다.
	@Test
	void doesNotOverwriteChangedRowOnReload() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		jdbcTemplate.update("UPDATE menu SET base_price = base_price + 100 WHERE id = ?", starbucksMenuId("카페 아메리카노 (HOT)"));
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(before);
	}

	// 샘플(ID 900000 이상)과 실데이터는 ID와 이름이 겹치지 않아 어느 순서로 적재해도 함께 있을 수 있다.
	@Test
	void coexistsWithSampleDataInEitherOrder() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, SAMPLE));
		Map<String, List<Map<String, Object>>> sampleOnly = snapshot();

		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(sampleRows()).isEqualTo(sampleOnly);
		assertThat(count("cafe")).isEqualTo(RealCafeMenuExpectation.CAFE_COUNT);
		for (String check : checks()) {
			assertThat(jdbcTemplate.queryForList(check)).as(check).isEmpty();
		}
		Map<String, List<Map<String, Object>>> both = snapshot();

		fixture.deleteAll();
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		assertSucceeded(RealCafeMenuData.run(mysql, SAMPLE));

		assertThat(snapshot()).isEqualTo(both);
	}

	// 샘플 행을 고쳐 실데이터의 지점명을 쓰게 되었다면 실데이터 적재가 충돌로 중단되고 샘플도 바뀌지 않는다.
	@Test
	void detectsConflictWithModifiedSampleData() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, SAMPLE));
		jdbcTemplate.update("UPDATE cafe SET name = '메가MGC커피 가천대역점' WHERE id = 900001");
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(before);
	}

	// README의 변경분 SQL 형식: 바꾸기 전 값일 때만 바꾸고, 결과가 기대와 다르면 오류로 전체를 롤백한다.
	@Test
	void guardedChangeScriptAppliesOnceAndStopsOnUnexpectedState() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		long menuId = starbucksMenuId("카페 아메리카노 (HOT)");
		int price = jdbcTemplate.queryForObject("SELECT base_price FROM menu WHERE id = ?", Integer.class, menuId);
		String change = Files.readString(RealCafeMenuData.DIR.resolve("changes/TEMPLATE-price-change.sql.example"),
				StandardCharsets.UTF_8)
				.replace("{menu_id}", Long.toString(menuId))
				.replace("{old_price}", Integer.toString(price))
				.replace("{new_price}", Integer.toString(price + 200));

		assertSucceeded(RealCafeMenuData.run(mysql, "0002-test.sql", change));
		assertThat(basePrice(menuId)).isEqualTo(price + 200);
		Map<String, List<Map<String, Object>>> applied = snapshot();

		// 다시 실행해도 바뀌지 않는다.
		assertSucceeded(RealCafeMenuData.run(mysql, "0002-test.sql", change));
		assertThat(snapshot()).isEqualTo(applied);

		// 바꾸기 전 값도, 바꾼 값도 아닌 상태면 중단하고 같은 트랜잭션의 앞선 변경도 롤백한다.
		jdbcTemplate.update("UPDATE menu SET base_price = 1 WHERE id = ?", menuId);
		Map<String, List<Map<String, Object>>> unexpected = snapshot();
		ExecResult result = RealCafeMenuData.run(mysql, "0002-test.sql",
				"START TRANSACTION;\nUPDATE cafe SET display_order = 9 WHERE id = 1;\n"
						+ change.replace("START TRANSACTION;", ""));
		assertThat(result.getExitCode()).isNotZero();
		assertThat(result.getStderr()).contains("Subquery returns more than 1 row");
		assertThat(snapshot()).isEqualTo(unexpected);
	}

	private long starbucksMenuId(String name) {
		return jdbcTemplate.queryForObject("SELECT m.id FROM menu m JOIN menu_category c ON c.id = m.category_id "
				+ "JOIN cafe f ON f.id = c.cafe_id WHERE f.name = '스타벅스 가천대학교점' AND m.name = ?", Long.class, name);
	}

	private int basePrice(long menuId) {
		return jdbcTemplate.queryForObject("SELECT base_price FROM menu WHERE id = ?", Integer.class, menuId);
	}

	private static List<String> optionNames(Menu menu) {
		return menu.groups().stream().flatMap(group -> group.options().stream()).map(Option::name).toList();
	}

	/** 판매 조합 매핑의 행마다 매핑의 가격, 원본 가격, DB에서 계산한 가격이 다르면 문제로 돌려준다 */
	private List<String> saleCombinationProblems(List<Map<String, String>> combinations) {
		Map<List<Long>, Sale> salesByIds = new HashMap<>();
		RealCafeMenuCatalog.sales(jdbcTemplate).forEach(sale -> salesByIds.put(ids(sale.menuId(), sale.optionIds()), sale));
		List<String> problems = new ArrayList<>();
		for (Map<String, String> row : combinations) {
			String priceId = row.get("source_price_id");
			List<Long> optionIds = Stream.of(row.get("temperature_option_id"), row.get("size_option_id"))
					.filter(id -> !id.isEmpty()).map(Long::parseLong).toList();
			Sale sale = salesByIds.get(ids(Long.parseLong(row.get("menu_id")), optionIds));
			Integer sourcePrice = expected.priceById.get(priceId);
			if (sale == null || !sale.combination().equals(expected.byPriceId.get(priceId))) {
				problems.add(priceId + ": 매핑의 메뉴·옵션이 원본 판매 조합과 다르다");
			}
			else if (!row.get("price").equals(String.valueOf(sourcePrice)) || sale.price() != sourcePrice) {
				problems.add(priceId + ": 매핑 " + row.get("price") + ", 원본 " + sourcePrice + ", DB " + sale.price());
			}
		}
		return problems;
	}

	private static List<Long> ids(long menuId, List<Long> optionIds) {
		return Stream.concat(Stream.of(menuId), optionIds.stream()).toList();
	}

	private void assertMappingRows(String file, String idColumn, String sql, String... columns) throws IOException {
		List<Map<String, String>> rows = mapping(file);
		assertThat(rows).as(file).isNotEmpty();
		for (Map<String, String> row : rows) {
			Map<String, Object> actual = jdbcTemplate.queryForMap(sql, Long.parseLong(row.get(idColumn)));
			for (String column : columns) {
				assertThat(String.valueOf(actual.get(column))).as(file + " " + row).isEqualTo(row.get(column));
			}
		}
		assertThat(rows).extracting(row -> row.get(idColumn)).doesNotHaveDuplicates();
	}

	private static List<Map<String, String>> mapping(String file) throws IOException {
		return RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("mapping").resolve(file));
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id < 900000", Integer.class);
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return TABLES.stream().collect(Collectors.toMap(table -> table,
				table -> jdbcTemplate.queryForList("SELECT * FROM " + table + " ORDER BY id")));
	}

	private Map<String, List<Map<String, Object>>> sampleRows() {
		return TABLES.stream().collect(Collectors.toMap(table -> table,
				table -> jdbcTemplate.queryForList("SELECT * FROM " + table + " WHERE id >= 900000 ORDER BY id")));
	}

	private static void assertSucceeded(ExecResult result) {
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
	}

	private static void assertFailedWithDuplicate(ExecResult result) {
		assertThat(result.getExitCode()).isNotZero();
		assertThat(result.getStderr()).contains("Duplicate entry");
	}

	private static List<String> checks() throws IOException {
		String sql = Files.readAllLines(CHECK, StandardCharsets.UTF_8).stream()
				.filter(line -> !line.strip().startsWith("--"))
				.collect(Collectors.joining("\n"));
		return Arrays.stream(sql.split(";")).map(String::strip).filter(statement -> !statement.isEmpty()).toList();
	}

}
