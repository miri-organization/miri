package com.miri.backend.cafe;

import static com.miri.backend.cafe.RealCafeMenuData.CHECK;
import static com.miri.backend.cafe.RealCafeMenuData.CUSTOM_OPTIONS;
import static com.miri.backend.cafe.RealCafeMenuData.INITIAL_LOAD;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;

/**
 * 추가 옵션 변경분(changes/0002-custom-options.sql)을 0001 위에 개발자와 같은 방식으로 적재해 확인한다.
 *
 * <p>기대값은 등록 SQL, 변환 도구, 매핑 파일을 쓰지 않는다. 원본 시트(source/OptionGroup.csv, Option.csv, Menu.csv)와
 * 아래에 따로 적은 승인 범위(2026-12-04 사용자 승인)만으로 만든다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class RealCafeMenuCustomOptionDataTests {

	/** 승인 범위: 그룹 이름 → 원본 메뉴 ID. 대표 커피 메뉴의 샷·시럽, 원본에 그룹이 있는 라떼의 우유 변경, 스타벅스 원두 */
	private static final Map<String, List<String>> APPROVED = new LinkedHashMap<>();

	static {
		List<String> coffee = List.of("PK002", "PK004", "PK024", "PK027", "PK028", "MG002", "MG007", "MG008", "MG010",
				"MG011", "MG012", "SB015", "SB016", "SB017", "SB019", "SB020", "SB021");
		APPROVED.put("샷 추가", coffee);
		APPROVED.put("시럽 추가", coffee);
		APPROVED.put("우유 변경", List.of("PK004", "PK024", "MG007", "MG010"));
		APPROVED.put("원두", List.of("SB001", "SB009", "SB010", "SB011", "SB013", "SB023", "SB024", "SB025", "SB026",
				"SB027", "SB028", "SB041", "SB047"));
	}

	/** SB023 커피 스타벅스 더블 샷은 매장 메뉴 목록에 1/2디카페인만 있다 */
	private static final Map<String, List<String>> RESTRICTED = Map.of("SB023|원두", List.of("1/2디카페인"));

	private static final int GROUP_COUNT = 63;

	private static final int OPTION_COUNT = 108;

	private static final String EXTRA_ROWS = """
			SELECT f.name AS cafe, m.name AS menu, g.name AS grp, g.min_select, g.max_select, o.name AS opt,
			       o.extra_price, o.is_default, o.is_active
			FROM menu_option o JOIN menu_option_group g ON g.id = o.group_id JOIN menu m ON m.id = g.menu_id
			JOIN menu_category c ON c.id = m.category_id JOIN cafe f ON f.id = c.cafe_id
			WHERE g.name NOT IN ('온도', '사이즈') AND g.id < 900000
			""";

	@Autowired
	private MySQLContainer mysql;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private CafeMenuFixture fixture;

	@BeforeEach
	void setUp() {
		fixture = new CafeMenuFixture(jdbcTemplate);
		fixture.deleteAll();
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void loadsApprovedCustomOptionsOnTopOfInitialLoad() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		Map<String, List<Map<String, Object>>> base = baseRows();

		assertSucceeded(RealCafeMenuData.run(mysql, CUSTOM_OPTIONS));

		List<String> expected = expectedRows();
		assertThat(expected).hasSize(OPTION_COUNT);
		assertThat(jdbcTemplate.queryForList(EXTRA_ROWS)).extracting(RealCafeMenuCustomOptionDataTests::row)
				.containsExactlyInAnyOrderElementsOf(expected);
		assertThat(count("menu_option_group")).isEqualTo(RealCafeMenuExpectation.GROUP_COUNT + GROUP_COUNT);
		assertThat(count("menu_option")).isEqualTo(RealCafeMenuExpectation.OPTION_COUNT + OPTION_COUNT);
		// 0001의 행(메뉴, 온도·사이즈 그룹과 옵션)은 그대로다.
		assertThat(baseRows()).isEqualTo(base);
		// 추가 그룹은 온도·사이즈 그룹 뒤에 나온다.
		assertThat(jdbcTemplate.queryForList("""
				SELECT g.id FROM menu_option_group g
				WHERE g.name NOT IN ('온도', '사이즈') AND g.display_order <= (
				  SELECT MAX(b.display_order) FROM menu_option_group b WHERE b.menu_id = g.menu_id AND b.name IN ('온도', '사이즈'))
				""", Long.class)).isEmpty();
	}

	@Test
	void keepsIdRangesAndIntegrityChecks() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		assertSucceeded(RealCafeMenuData.run(mysql, CUSTOM_OPTIONS));

		assertThat(jdbcTemplate.queryForObject("""
				SELECT (SELECT COUNT(*) FROM menu_option_group g JOIN menu m ON m.id = g.menu_id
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
	void reloadingChangesNothing() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		assertSucceeded(RealCafeMenuData.run(mysql, CUSTOM_OPTIONS));
		Map<String, List<Map<String, Object>>> loaded = snapshot();

		assertSucceeded(RealCafeMenuData.run(mysql, CUSTOM_OPTIONS));
		// 0002를 적용한 DB에 0001을 다시 실행해도 바뀌지 않는다(0001에는 추가 옵션이 없다).
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));

		assertThat(snapshot()).isEqualTo(loaded);
	}

	@Test
	void rollsBackEverythingOnConflictingRow() throws Exception {
		assertSucceeded(RealCafeMenuData.run(mysql, INITIAL_LOAD));
		// 0002의 마지막 옵션 ID(매핑 파일의 마지막 행)를 다른 내용으로 먼저 차지한다. 앞선 그룹·옵션도 모두 롤백되어야 한다.
		List<Map<String, String>> mapped = RealCafeMenuData.readCsv(
				RealCafeMenuData.DIR.resolve("mapping").resolve("menu_option.csv"));
		Map<String, String> last = mapped.getLast();
		assertThat(last.get("group_name")).isNotIn("온도", "사이즈");
		long baseGroupId = jdbcTemplate.queryForObject(
				"SELECT MIN(id) FROM menu_option_group WHERE id DIV 10000 = ? AND id < 900000", Long.class,
				Long.parseLong(last.get("option_id")) / 100000);
		jdbcTemplate.update("INSERT INTO menu_option (id, group_id, name, extra_price, is_default, display_order, is_active)"
				+ " VALUES (?, ?, '충돌 옵션', 0, FALSE, 99, TRUE)", Long.parseLong(last.get("option_id")), baseGroupId);
		Map<String, List<Map<String, Object>>> before = snapshot();

		ExecResult result = RealCafeMenuData.run(mysql, CUSTOM_OPTIONS);

		assertThat(result.getExitCode()).isNotZero();
		assertThat(result.getStderr()).contains("Duplicate entry");
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void failsWithoutInitialLoadAndChangesNothing() throws Exception {
		ExecResult result = RealCafeMenuData.run(mysql, CUSTOM_OPTIONS);

		assertThat(result.getExitCode()).isNotZero();
		assertThat(result.getStderr()).contains("foreign key constraint");
		assertThat(count("menu_option_group")).isZero();
		assertThat(count("menu_option")).isZero();
	}

	/** 원본 시트와 승인 범위로 만든 기대 행: 지점|메뉴|그룹|최소|최대|옵션|추가 가격|기본값|판매 */
	private static List<String> expectedRows() throws IOException {
		Map<String, Map<String, String>> menus = new LinkedHashMap<>();
		for (Map<String, String> menu : RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("source/Menu.csv"))) {
			menus.put(menu.get("menu_id"), menu);
		}
		Map<String, Map<String, String>> groups = new LinkedHashMap<>();
		for (Map<String, String> group : RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("source/OptionGroup.csv"))) {
			groups.put(group.get("menu_id") + "|" + group.get("group_name"), group);
		}
		Map<String, List<Map<String, String>>> options = new LinkedHashMap<>();
		for (Map<String, String> option : RealCafeMenuData.readCsv(RealCafeMenuData.DIR.resolve("source/Option.csv"))) {
			options.computeIfAbsent(option.get("option_group_id"), id -> new ArrayList<>()).add(option);
		}
		List<String> rows = new ArrayList<>();
		APPROVED.forEach((groupName, menuIds) -> {
			for (String menuId : menuIds) {
				Map<String, String> group = groups.get(menuId + "|" + groupName);
				assertThat(group).as(menuId + " " + groupName).isNotNull();
				List<String> allowed = RESTRICTED.get(menuId + "|" + groupName);
				List<Map<String, String>> chosen = options.get(group.get("option_group_id")).stream()
						.filter(option -> allowed == null || allowed.contains(option.get("option_name"))).toList();
				int max = Math.min(Integer.parseInt(group.get("max_select")), chosen.size());
				Map<String, String> menu = menus.get(menuId);
				String cafe = RealCafeMenuExpectation.CAFES.get(menu.get("cafe_id")).name();
				List<String> names = RealCafeMenuExpectation.SPLIT_MENUS.contains(menuId)
						? List.of(RealCafeMenuExpectation.splitName(menu.get("menu_name"), "HOT"),
								RealCafeMenuExpectation.splitName(menu.get("menu_name"), "ICE"))
						: List.of(menu.get("menu_name"));
				for (String name : names) {
					for (Map<String, String> option : chosen) {
						rows.add(String.join("|", cafe, name, groupName, group.get("min_select"), Integer.toString(max),
								option.get("option_name"), option.get("additional_price_krw"), "false", "true"));
					}
				}
			}
		});
		return rows;
	}

	private static String row(Map<String, Object> row) {
		return String.join("|", String.valueOf(row.get("cafe")), String.valueOf(row.get("menu")),
				String.valueOf(row.get("grp")), String.valueOf(row.get("min_select")),
				String.valueOf(row.get("max_select")), String.valueOf(row.get("opt")),
				String.valueOf(row.get("extra_price")), String.valueOf(row.get("is_default")),
				String.valueOf(row.get("is_active")));
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE id < 900000", Integer.class);
	}

	private Map<String, List<Map<String, Object>>> baseRows() {
		return Map.of(
				"menu", jdbcTemplate.queryForList("SELECT * FROM menu ORDER BY id"),
				"menu_option_group", jdbcTemplate.queryForList(
						"SELECT * FROM menu_option_group WHERE name IN ('온도', '사이즈') ORDER BY id"),
				"menu_option", jdbcTemplate.queryForList("""
						SELECT o.* FROM menu_option o JOIN menu_option_group g ON g.id = o.group_id
						WHERE g.name IN ('온도', '사이즈') ORDER BY o.id"""));
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return List.of("cafe", "menu_category", "menu", "menu_option_group", "menu_option").stream()
				.collect(Collectors.toMap(table -> table,
						table -> jdbcTemplate.queryForList("SELECT * FROM " + table + " ORDER BY id")));
	}

	private static void assertSucceeded(ExecResult result) {
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
	}

	private static List<String> checks() throws IOException {
		String sql = Files.readAllLines(CHECK, StandardCharsets.UTF_8).stream()
				.filter(line -> !line.strip().startsWith("--"))
				.collect(Collectors.joining("\n"));
		return Arrays.stream(sql.split(";")).map(String::strip).filter(statement -> !statement.isEmpty()).toList();
	}

}
