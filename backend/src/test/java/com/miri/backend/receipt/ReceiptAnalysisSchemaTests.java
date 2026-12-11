package com.miri.backend.receipt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V14의 분석 시도·비교 항목·분석 줄 제약을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다.
 *
 * <p>영수증 1에는 리비전 1(과거)과 2(현재)가 있다. 기본 시도 행은 리비전 2의 대기 중인 Fake 시도다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ReceiptAnalysisSchemaTests {

	private static final String SUCCEEDED = "status='SUCCEEDED', claim_token=UNHEX(REPEAT('ab',16)), "
			+ "started_at='2026-12-01 04:41:00', lease_until='2026-12-01 04:42:00', finished_at='2026-12-01 04:41:30', "
			+ "coverage='COMPLETE', comparison_version=0, edit_version=0";

	private static final String RUNNING = "status='RUNNING', claim_token=UNHEX(REPEAT('ab',16)), "
			+ "started_at='2026-12-01 04:41:00', lease_until='2026-12-01 04:42:00'";

	private static final String KEY_A = "UNHEX(REPEAT('aa',32))";

	private static final String KEY_B = "UNHEX(REPEAT('bb',32))";

	@Autowired
	private JdbcTemplate jdbc;

	private int nextId = 1;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbc);
		long host = fixture.member("schema-host@example.com", "schemahost");
		OrderTestData.catalog(jdbc);
		jdbc.update("""
				INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, expected_return_at,
				  max_quantity, ordered_quantity, status, closed_at, purchase_started_at, created_at, updated_at)
				VALUES (1, ?, 1, '스키마', '도서관', '2026-12-01 04:00:00', '2026-12-01 08:00:00', 10, 0, 'PURCHASING',
				  '2026-12-01 04:00:00', '2026-12-01 04:10:00', '2026-12-01 03:00:00', '2026-12-01 04:10:00')
				""", host);
		jdbc.update("INSERT INTO receipt (id, recruitment_id, last_revision, created_at, updated_at) "
				+ "VALUES (1, 1, 2, '2026-12-01 04:20:00', '2026-12-01 04:30:00')");
		image(1, 0);
		image(2, 1);
	}

	private void image(int revision, int current) {
		jdbc.update("""
				INSERT INTO receipt_image (receipt_id, revision, is_current, storage_key, content_type, byte_size, width,
				  height, uploaded_at, file_expires_at, detail_expires_at, next_delete_at)
				VALUES (1, ?, ?, UNHEX(REPLACE(UUID(), '-', '')), 'image/png', 1000, 400, 300, '2026-12-01 04:20:00',
				  '2026-12-02 04:20:00', '2026-12-03 04:20:00', '2026-12-02 04:20:00')
				""", revision, current);
	}

	@Test
	void appliesV14AfterEarlierMigrations() {
		List<String> versions = jdbc.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		// V15는 Task 8-5b의 구매 확정 요약 컬럼이다(RecruitmentConfirmSummaryMigrationTests).
		assertThat(versions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "12", "13", "14", "15");
	}

	@Test
	void upgradesFromV13WithOnlyTheReceiptAnalysisMigration() {
		try (MySQLContainer database = new MySQLContainer("mysql:8.4.13")) {
			database.start();
			Flyway before = flyway(database, MigrationVersion.fromVersion("13"));
			before.migrate();
			assertThat(before.info().current().getVersion().getVersion()).isEqualTo("13");

			// V15(Task 8-5b) 이후에도 V13에서 V14 하나만 적용되는지 확인하도록 목표를 V14로 둔다.
			Flyway latest = flyway(database, MigrationVersion.fromVersion("14"));
			assertThat(latest.info().pending()).extracting(MigrationInfo::getVersion)
					.containsExactly(MigrationVersion.fromVersion("14"));
			assertThat(latest.migrate().migrationsExecuted).isEqualTo(1);
			latest.validate();
		}
	}

	private static Flyway flyway(MySQLContainer database, MigrationVersion target) {
		return Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
				.target(target).load();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"status='PENDING'",
			RUNNING,
			SUCCEEDED,
			SUCCEEDED + ", coverage='PARTIAL', comparison_version=2, edit_version=3",
			SUCCEEDED + ", used_at='2026-12-01 04:50:00'",
			// 상세를 지운 성공 시도는 판독 범위와 버전을 비운다.
			SUCCEEDED + ", coverage=NULL, comparison_version=NULL, edit_version=NULL, detail_purged_at='2026-12-03 05:00:00'",
			"status='FAILED', failure_code='WORKER_LOST', finished_at='2026-12-01 04:50:00'",
			RUNNING + ", status='FAILED', failure_code='INVALID_RESPONSE', finished_at='2026-12-01 04:41:10'",
			"status='INVALIDATED', invalidation_code='REPLACED', finished_at='2026-12-01 04:50:00'",
			RUNNING + ", analyzer_mode='EXTERNAL', dispatch_state='DISPATCHING', dispatch_started_at='2026-12-01 04:41:05'" })
	void acceptsConsistentAttempts(String assignments) {
		assertThatCode(() -> insertAnalysis(assignments)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			// 허용되지 않은 상태는 종료 시각 조건도 함께 어기므로 둘 중 하나로 보고된다.
			"status='DONE' | ck_receipt_analysis_status/ck_receipt_analysis_finished",
			"status='pending' | ck_receipt_analysis_status/ck_receipt_analysis_finished",
			"analyzer_mode='MOCK' | ck_receipt_analysis_mode",
			RUNNING + ", analyzer_mode='EXTERNAL', dispatch_state='LOST', dispatch_started_at='2026-12-01 04:41:05' | ck_receipt_analysis_dispatch",
			"schema_version=0 | ck_receipt_analysis_schema",
			RUNNING + ", dispatch_state='SENT', dispatch_started_at='2026-12-01 04:41:05' | ck_receipt_analysis_fake",
			"status='FAILED', failure_code='TIMEOUT', finished_at='2026-12-01 04:50:00', claim_token=UNHEX(REPEAT('ab',16)) | ck_receipt_analysis_claim",
			RUNNING + ", lease_until='2026-12-01 04:41:00' | ck_receipt_analysis_claim",
			RUNNING + ", status='PENDING' | ck_receipt_analysis_pending",
			"status='SUCCEEDED', finished_at='2026-12-01 04:41:30', coverage='COMPLETE', comparison_version=0, edit_version=0 | ck_receipt_analysis_claimed",
			RUNNING + ", analyzer_mode='EXTERNAL', dispatch_state='SENT' | ck_receipt_analysis_dispatch_claimed",
			RUNNING + ", finished_at='2026-12-01 04:41:30' | ck_receipt_analysis_finished",
			SUCCEEDED + ", finished_at=NULL | ck_receipt_analysis_finished",
			"status='FAILED', finished_at='2026-12-01 04:50:00' | ck_receipt_analysis_failure",
			SUCCEEDED + ", failure_code='TIMEOUT' | ck_receipt_analysis_failure",
			"status='INVALIDATED', invalidation_code='CANCELLED', finished_at='2026-12-01 04:50:00' | ck_receipt_analysis_invalidation",
			"status='FAILED', failure_code='TIMEOUT', invalidation_code='REPLACED', finished_at='2026-12-01 04:50:00' | ck_receipt_analysis_invalidation",
			"status='FAILED', failure_code='TIMEOUT', finished_at='2026-12-01 04:50:00', used_at='2026-12-01 04:55:00' | ck_receipt_analysis_used",
			"status='FAILED', failure_code='TIMEOUT', finished_at='2026-12-01 04:50:00', detail_purged_at='2026-12-03 05:00:00' | ck_receipt_analysis_purged",
			SUCCEEDED + ", coverage=NULL | ck_receipt_analysis_detail",
			SUCCEEDED + ", coverage='UNREADABLE' | ck_receipt_analysis_detail",
			SUCCEEDED + ", edit_version=NULL | ck_receipt_analysis_detail",
			SUCCEEDED + ", comparison_version=2, edit_version=1 | ck_receipt_analysis_detail",
			SUCCEEDED + ", detail_purged_at='2026-12-03 05:00:00' | ck_receipt_analysis_detail",
			"status='FAILED', failure_code='TIMEOUT', finished_at='2026-12-01 04:50:00', coverage='COMPLETE' | ck_receipt_analysis_detail" })
	void rejectsInconsistentAttempts(String assignments, String constraints) {
		assertThatThrownBy(() -> insertAnalysis(assignments)).isInstanceOf(DataAccessException.class)
				.satisfies(failure -> assertThat(List.of(constraints.split("/")))
						.anyMatch(name -> failure.getMessage().contains("Check constraint '" + name + "' is violated")));
	}

	@Test
	void invalidatedAttemptRequiresAReasonOnInsertAndUpdate() {
		assertThatThrownBy(() -> insertAnalysis("status='INVALIDATED', finished_at='2026-12-01 04:50:00'"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("ck_receipt_analysis_invalidation");

		long attempt = insertAnalysis("status='INVALIDATED', invalidation_code='REPLACED', "
				+ "finished_at='2026-12-01 04:50:00'");
		assertThatThrownBy(() -> jdbc.update("UPDATE receipt_analysis SET invalidation_code = NULL WHERE id = ?", attempt))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("ck_receipt_analysis_invalidation");
	}

	@Test
	void allowsOnlyOneActiveAttemptPerReceipt() {
		insertAnalysis("status='PENDING'");
		insertAnalysis(SUCCEEDED);
		insertAnalysis("status='FAILED', failure_code='TIMEOUT', finished_at='2026-12-01 04:50:00'");

		assertThatThrownBy(() -> insertAnalysis(RUNNING)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("uk_receipt_analysis_active");
		jdbc.update("UPDATE receipt_analysis SET status='INVALIDATED', invalidation_code='REPLACED', "
				+ "finished_at='2026-12-01 04:50:00' WHERE status='PENDING'");
		assertThatCode(() -> insertAnalysis(RUNNING)).doesNotThrowAnyException();
	}

	@Test
	void rejectsReusedRequestKeyAndUnknownRevision() {
		insertAnalysis("request_key=UNHEX(REPEAT('11',16)), " + SUCCEEDED);

		assertThatThrownBy(() -> insertAnalysis("request_key=UNHEX(REPEAT('11',16)), receipt_revision=1"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("uk_receipt_analysis_request");
		assertThatThrownBy(() -> insertAnalysis("receipt_revision=3")).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("fk_receipt_analysis_image");
	}

	@Test
	void linesReferOnlyToItemsOfTheSameAnalysisAndSlot() {
		long first = insertAnalysis(SUCCEEDED);
		long second = insertAnalysis("receipt_revision=1, " + SUCCEEDED);
		insertItem(first, "INITIAL", KEY_A, "kind='ORDERED', ordered_quantity=2, known_quantity=2, receipt_quantity=2, result='MATCH'");
		insertItem(second, "CURRENT", KEY_B, "kind='ORDERED', ordered_quantity=1, known_quantity=0, result='UNKNOWN'");

		assertThatCode(() -> insertLine(first, "INITIAL", 1, KEY_A)).doesNotThrowAnyException();
		assertThatCode(() -> insertLine(first, "INITIAL", 2, "NULL")).doesNotThrowAnyException();
		// 다른 슬롯이나 다른 분석의 비교 항목은 참조할 수 없다.
		assertThatThrownBy(() -> insertLine(first, "CURRENT", 3, KEY_A)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("fk_analysis_line_item");
		assertThatThrownBy(() -> insertLine(first, "INITIAL", 4, KEY_B)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("fk_analysis_line_item");
		assertThatThrownBy(() -> insertLine(second, "CURRENT", 1, KEY_A)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("fk_analysis_line_item");
	}

	@Test
	void rejectsDuplicateRowsInTheSameSlotButAllowsBothSlots() {
		long analysis = insertAnalysis(SUCCEEDED);
		String match = "kind='ORDERED', ordered_quantity=2, known_quantity=2, receipt_quantity=2, result='MATCH'";
		insertItem(analysis, "INITIAL", KEY_A, match);
		insertItem(analysis, "CURRENT", KEY_A, match);
		insertLine(analysis, "INITIAL", 1, KEY_A);
		insertLine(analysis, "CURRENT", 1, KEY_A);

		assertThatThrownBy(() -> insertItem(analysis, "INITIAL", KEY_A, match)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("PRIMARY");
		assertThatThrownBy(() -> insertLine(analysis, "CURRENT", 1, "NULL")).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("PRIMARY");
		assertThatThrownBy(() -> insertItem(analysis, "OTHER", KEY_B, match)).isInstanceOf(DataAccessException.class);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"kind='ORDERED', ordered_quantity=2, known_quantity=2, receipt_quantity=2, result='MATCH'",
			"kind='ORDERED', ordered_quantity=2, known_quantity=1, receipt_quantity=1, result='MISMATCH'",
			"kind='ORDERED', ordered_quantity=2, known_quantity=3, result='MISMATCH'",
			"kind='ORDERED', ordered_quantity=2, known_quantity=0, receipt_quantity=0, result='MISMATCH'",
			"kind='ORDERED', ordered_quantity=2, known_quantity=1, result='UNKNOWN'",
			"kind='EXTRA', ordered_quantity=0, known_quantity=1, receipt_quantity=1, result='MISMATCH'",
			"kind='EXTRA', ordered_quantity=0, known_quantity=0, result='UNKNOWN'" })
	void acceptsComparisonResultsAllowedByTheContract(String assignments) {
		long analysis = insertAnalysis(SUCCEEDED);
		assertThatCode(() -> insertItem(analysis, "INITIAL", KEY_A, assignments)).doesNotThrowAnyException();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"kind='ORDERED', ordered_quantity=0, known_quantity=0, result='UNKNOWN' | ck_comparison_item_kind",
			"kind='EXTRA', ordered_quantity=1, known_quantity=0, result='UNKNOWN' | ck_comparison_item_kind",
			"kind='OTHER', ordered_quantity=1, known_quantity=0, result='UNKNOWN' | ck_comparison_item_kind",
			"kind='ORDERED', ordered_quantity=2, known_quantity=1, receipt_quantity=3, result='MISMATCH' | ck_comparison_item_receipt",
			"kind='ORDERED', ordered_quantity=2, known_quantity=2, result='MATCH' | ck_comparison_item_result",
			"kind='EXTRA', ordered_quantity=0, known_quantity=0, receipt_quantity=0, result='MATCH' | ck_comparison_item_result",
			"kind='ORDERED', ordered_quantity=2, known_quantity=2, receipt_quantity=2, result='MISMATCH' | ck_comparison_item_result",
			"kind='ORDERED', ordered_quantity=2, known_quantity=2, receipt_quantity=2, result='UNKNOWN' | ck_comparison_item_result",
			"kind='ORDERED', ordered_quantity=2, known_quantity=3, result='UNKNOWN' | ck_comparison_item_result",
			"kind='ORDERED', ordered_quantity=2, known_quantity=1, result='UNKNOWN', review='{}' | ck_comparison_item_review" })
	void rejectsComparisonResultsOutsideTheContract(String assignments, String constraint) {
		long analysis = insertAnalysis(SUCCEEDED);
		assertThatThrownBy(() -> insertItem(analysis, "INITIAL", KEY_A, assignments))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', quoteCharacter = '"', value = {
			"line_no=0 | ck_analysis_line_no",
			"line_no=102 | ck_analysis_line_no",
			"kind='LINE' | ck_analysis_line_kind",
			"source='USER' | ck_analysis_line_source",
			"match_status='LINKED' | ck_analysis_line_status",
			"candidate_scope='SOME' | ck_analysis_line_scope",
			"temperature='hot' | ck_analysis_line_temperature",
			"quantity=0 | ck_analysis_line_quantity",
			"quantity=1000 | ck_analysis_line_quantity",
			"reviewed_at='2026-12-01 05:00:00' | ck_analysis_line_review" })
	void rejectsLinesOutsideTheContract(String assignments, String constraint) {
		long analysis = insertAnalysis(SUCCEEDED);
		assertThatThrownBy(() -> jdbc.update(lineSql(analysis, "INITIAL", 1, "NULL", assignments)))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint '" + constraint + "' is violated");
	}

	@Test
	void acceptsTheSystemLineNumberAndQuantityBounds() {
		long analysis = insertAnalysis(SUCCEEDED);
		assertThatCode(() -> jdbc.update(lineSql(analysis, "INITIAL", 101, "NULL",
				"kind='UNREADABLE_REGION', source='SYSTEM', raw_text=NULL"))).doesNotThrowAnyException();
		assertThatCode(() -> jdbc.update(lineSql(analysis, "INITIAL", 1, "NULL", "quantity=999, temperature='ICE'")))
				.doesNotThrowAnyException();
	}

	/** 기본 대기 행에 {@code assignments}를 덮어써 넣는다. 같은 컬럼은 나중 값이 이긴다. */
	private long insertAnalysis(String assignments) {
		Map<String, String> columns = new LinkedHashMap<>();
		columns.put("id", Integer.toString(nextId));
		columns.put("receipt_id", "1");
		columns.put("receipt_revision", "2");
		columns.put("request_key", "UNHEX(REPLACE(UUID(), '-', ''))");
		columns.put("status", "'PENDING'");
		columns.put("analyzer_mode", "'FAKE'");
		columns.put("dispatch_state", "'NOT_SENT'");
		columns.put("requested_at", "'2026-12-01 04:40:00'");
		columns.put("schema_version", "1");
		columns.put("prompt_version", "'prompt-v1'");
		columns.put("matcher_version", "'matcher-v1'");
		override(columns, assignments);
		jdbc.update("INSERT INTO receipt_analysis (" + String.join(", ", columns.keySet()) + ") VALUES ("
				+ String.join(", ", columns.values()) + ")");
		return nextId++;
	}

	private static void override(Map<String, String> columns, String assignments) {
		for (String assignment : assignments.split(",\\s*(?=[a-z_]+=)")) {
			String[] pair = assignment.split("=", 2);
			columns.put(pair[0].trim(), pair[1].trim());
		}
	}

	private void insertItem(long analysisId, String slot, String key, String assignments) {
		jdbc.update("INSERT INTO comparison_item SET analysis_id=" + analysisId + ", snapshot_slot='" + slot
				+ "', target_key=" + key + ", menu_id=101, option_ids='[]', menu_name='크로플', option_labels='[]', "
				+ assignments);
	}

	private void insertLine(long analysisId, String slot, int lineNo, String key) {
		String status = key.equals("NULL") ? "match_status='UNRESOLVED', candidate_scope='ALL'"
				: "match_status='MATCHED', candidate_scope='NONE'";
		jdbc.update(lineSql(analysisId, slot, lineNo, key, status));
	}

	/** 기본 미연결 줄에 {@code assignments}를 덮어쓴다. */
	private static String lineSql(long analysisId, String slot, int lineNo, String key, String assignments) {
		Map<String, String> columns = new LinkedHashMap<>();
		columns.put("analysis_id", Long.toString(analysisId));
		columns.put("snapshot_slot", "'" + slot + "'");
		columns.put("line_no", Integer.toString(lineNo));
		columns.put("kind", "'ITEM'");
		columns.put("source", "'MODEL'");
		columns.put("raw_text", "'크로플 2'");
		columns.put("issues", "'[]'");
		columns.put("target_key", key);
		columns.put("match_status", "'UNRESOLVED'");
		columns.put("candidate_scope", "'ALL'");
		columns.put("candidate_keys", "'[]'");
		override(columns, assignments);
		return "INSERT INTO analysis_line SET " + columns.entrySet().stream()
				.map(entry -> entry.getKey() + "=" + entry.getValue()).collect(Collectors.joining(", "));
	}

}
