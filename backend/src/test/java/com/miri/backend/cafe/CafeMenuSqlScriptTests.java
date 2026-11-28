package com.miri.backend.cafe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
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
import org.testcontainers.utility.MountableFile;

import com.miri.backend.TestcontainersConfiguration;

/**
 * backend/sql의 샘플·점검 SQL을 개발자와 같은 방식(컨테이너 안의 mysql 클라이언트)으로 실행한다.
 * 클라이언트가 별도 연결에서 커밋하므로 테스트 트랜잭션을 쓰지 않고 매번 데이터를 지운다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class CafeMenuSqlScriptTests {

	private static final Path SAMPLE = Path.of("sql", "sample-cafe-menu.sql");

	private static final Path CHECK = Path.of("sql", "check-cafe-menu.sql");

	private static final List<String> TABLES = List.of("cafe", "menu_category", "menu", "menu_option_group",
			"menu_option");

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
	void reloadingIdenticalSampleChangesNothing() throws Exception {
		assertSucceeded(runSample());
		Map<String, List<Map<String, Object>>> loaded = snapshot();

		assertSucceeded(runSample());

		assertThat(snapshot()).isEqualTo(loaded);
		assertThat(loaded.get("cafe")).hasSize(2);
		assertThat(loaded.get("menu_category")).hasSize(6);
		assertThat(loaded.get("menu")).hasSize(11);
		assertThat(loaded.get("menu_option_group")).hasSize(20);
		assertThat(loaded.get("menu_option")).hasSize(41);
	}

	@Test
	void stopsWhenExistingCafeHasSameNameWithDifferentId() throws Exception {
		// 실제 데이터로 같은 지점이 이미 등록된 경우
		fixture.cafe(1, "메가커피 가천대역점", null, 0, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(runSample());

		assertThat(snapshot()).isEqualTo(before);
	}

	// 지점명을 바꾸기 전의 샘플을 적재한 로컬 DB에서 다시 실행하는 경우
	@Test
	void stopsWhenPreviousSampleVersionIsLoaded() throws Exception {
		fixture.cafe(900001, "미리커피 샘플역점", "샘플 주소 1 (가상)", 1, true);
		fixture.cafe(900002, "테스트다방 샘플관점", null, 2, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(runSample());

		assertThat(snapshot()).isEqualTo(before);

		// backend/README.md에 안내한 지점명 변경 SQL을 실행하면 다시 적재할 수 있다.
		jdbcTemplate.update("UPDATE cafe SET name = '메가커피 가천대역점', address = NULL "
				+ "WHERE id = 900001 AND name = '미리커피 샘플역점'");
		jdbcTemplate.update("UPDATE cafe SET name = '스타벅스 가천대점' WHERE id = 900002 AND name = '테스트다방 샘플관점'");
		assertSucceeded(runSample());
		assertThat(snapshot().get("menu_option")).hasSize(41);
	}

	@Test
	void stopsWhenExistingCafeHasSameIdWithDifferentName() throws Exception {
		fixture.cafe(900001, "실제 카페", null, 0, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(runSample());

		assertThat(snapshot()).isEqualTo(before);
	}

	// 마지막 INSERT에서 충돌하므로 앞에서 넣은 카페, 카테고리, 메뉴, 그룹이 모두 롤백되어야 한다.
	@Test
	void rollsBackEarlierTablesWhenLastStatementFails() throws Exception {
		fixture.cafe(1, "실제카페", null, 0, true);
		fixture.category(10, 1, "커피", 0, true);
		fixture.menu(100, 10, "아메리카노", 2000, 0, true);
		fixture.group(1000, 100, "온도", 1, 1, 0);
		fixture.option(904048, 1000, "HOT", 0, true, 0, true);
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(runSample());

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void doesNotOverwriteModifiedSampleRow() throws Exception {
		assertSucceeded(runSample());
		jdbcTemplate.update("UPDATE menu SET base_price = 1 WHERE id = 902001");
		jdbcTemplate.update("DELETE FROM menu_option WHERE id = 904048");
		Map<String, List<Map<String, Object>>> before = snapshot();

		assertFailedWithDuplicate(runSample());

		// 수정한 행을 되돌리지 않고, 지운 옵션도 다시 넣지 않는다(전체 롤백).
		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void sampleDataPassesIntegrityChecks() throws Exception {
		assertSucceeded(runSample());

		for (String check : checks()) {
			assertThat(jdbcTemplate.queryForList(check)).as(check).isEmpty();
		}
	}

	@Test
	void integrityChecksDetectUnorderableRequiredGroup() throws Exception {
		assertSucceeded(runSample());
		// 콜드브루의 필수 온도 그룹에서 유일한 옵션을 판매 중단한다.
		jdbcTemplate.update("UPDATE menu_option SET is_active = FALSE, is_default = FALSE WHERE id = 904015");

		List<Integer> problems = checks().stream().map(check -> jdbcTemplate.queryForList(check).size()).toList();

		// 1: 최소 선택 개수 미달, 5: 필수 단일 그룹의 기본값 없음
		assertThat(problems).containsExactly(1, 0, 0, 0, 1, 0, 0);
	}

	// 7번 점검: 기본 가격 + 가장 비싼 옵션 조합이 INT를 넘는 메뉴를 찾는다. 정확히 INT 최댓값은 허용한다.
	@Test
	void integrityChecksDetectPriceOverflow() throws Exception {
		assertSucceeded(runSample());
		// 아메리카노(902001): 온도 ICE 500 + 사이즈 라지 1000 + 샷 2샷 1000 = 옵션 최대 2500
		jdbcTemplate.update("UPDATE menu SET base_price = ? WHERE id = 902001", Integer.MAX_VALUE - 2500);
		String check = checks().get(6);

		assertThat(jdbcTemplate.queryForList(check)).isEmpty();

		jdbcTemplate.update("UPDATE menu SET base_price = ? WHERE id = 902001", Integer.MAX_VALUE - 2499);

		assertThat(jdbcTemplate.queryForList(check)).singleElement()
				.satisfies(row -> assertThat(row).containsEntry("menu_id", 902001L));
	}

	private ExecResult runSample() throws IOException, InterruptedException {
		mysql.copyFileToContainer(MountableFile.forHostPath(SAMPLE), "/tmp/sample-cafe-menu.sql");
		// 개발자가 실행하는 명령과 같다. --force 없이 첫 오류에서 종료한다.
		return mysql.execInContainer("sh", "-c", "MYSQL_PWD=" + mysql.getPassword()
				+ " mysql --default-character-set=utf8mb4 -u " + mysql.getUsername() + " "
				+ mysql.getDatabaseName() + " < /tmp/sample-cafe-menu.sql");
	}

	private static void assertSucceeded(ExecResult result) {
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
	}

	private static void assertFailedWithDuplicate(ExecResult result) {
		assertThat(result.getExitCode()).isNotZero();
		assertThat(result.getStderr()).contains("Duplicate entry");
	}

	private Map<String, List<Map<String, Object>>> snapshot() {
		return TABLES.stream().collect(Collectors.toMap(table -> table,
				table -> jdbcTemplate.queryForList("SELECT * FROM " + table + " ORDER BY id")));
	}

	private static List<String> checks() throws IOException {
		String sql = Files.readAllLines(CHECK, StandardCharsets.UTF_8).stream()
				.filter(line -> !line.strip().startsWith("--"))
				.collect(Collectors.joining("\n"));
		return Arrays.stream(sql.split(";")).map(String::strip).filter(statement -> !statement.isEmpty()).toList();
	}

}
