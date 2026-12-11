package com.miri.backend.receipt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationInfo;
import org.flywaydb.core.api.MigrationVersion;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V15(Task 8-5b 구매 확정 요약)를 V14 데이터 위에 적용한다. 별도 Testcontainers MySQL을 쓰며 개발 DB를 쓰지 않는다.
 */
class RecruitmentConfirmSummaryMigrationTests {

	@Test
	void backfillsConfirmedRecruitmentsAndGuardsThePair() {
		try (MySQLContainer database = new MySQLContainer("mysql:8.4.13")) {
			database.start();
			flyway(database, MigrationVersion.fromVersion("14")).migrate();
			JdbcTemplate jdbc = new JdbcTemplate(
					new DriverManagerDataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword()));
			RecruitmentFixture fixture = new RecruitmentFixture(jdbc);
			ReceiptAnalysisTestData data = new ReceiptAnalysisTestData(jdbc);
			OrderTestData.catalog(jdbc);
			long host = fixture.member("migration-host@example.com", "migrationhost");
			long confirmedWithoutReceipt = data.purchasingRecruitment(host);
			data.confirmPurchase(confirmedWithoutReceipt);
			long completedWithReceipt = data.purchasingRecruitment(host);
			data.receipt(completedWithReceipt);
			jdbc.update("UPDATE recruitment SET status = 'COMPLETED', confirmed_at = '2026-12-01 04:50:00', "
					+ "completed_at = '2026-12-01 05:00:00' WHERE id = ?", completedWithReceipt);
			long purchasing = data.purchasingRecruitment(host);
			data.receipt(purchasing);

			Flyway latest = flyway(database, MigrationVersion.LATEST);
			assertThat(latest.info().pending()).extracting(MigrationInfo::getVersion)
					.containsExactly(MigrationVersion.fromVersion("15"));
			latest.migrate();
			latest.validate();

			assertThat(summary(jdbc, confirmedWithoutReceipt)).containsExactly("MANUAL", "NO_RECEIPT");
			assertThat(summary(jdbc, completedWithReceipt)).containsExactly("MANUAL", "NOT_USED");
			assertThat(summary(jdbc, purchasing)).containsExactly(null, null);
			for (String invalid : new String[] {"'AI_ASSISTED', 'NOT_USED'", "'MANUAL', 'USED'", "'MANUAL', NULL",
					"NULL, 'NO_RECEIPT'", "'manual', 'NO_RECEIPT'", "'AUTO', 'USED'"}) {
				String[] values = invalid.split(", ");
				assertThatThrownBy(() -> jdbc.update("UPDATE recruitment SET confirm_path = " + values[0]
						+ ", analysis_usage = " + values[1] + " WHERE id = ?", purchasing))
						.as(invalid).isInstanceOf(DataAccessException.class)
						.hasMessageContaining("ck_recruitment_confirm_summary");
			}
			jdbc.update("UPDATE recruitment SET confirm_path = 'AI_ASSISTED', analysis_usage = 'USED' WHERE id = ?",
					purchasing);
			assertThat(summary(jdbc, purchasing)).containsExactly("AI_ASSISTED", "USED");
		}
	}

	private static java.util.List<String> summary(JdbcTemplate jdbc, long recruitmentId) {
		return jdbc.queryForObject("SELECT confirm_path, analysis_usage FROM recruitment WHERE id = ?",
				(row, n) -> Arrays.asList(row.getString(1), row.getString(2)), recruitmentId);
	}

	private static Flyway flyway(MySQLContainer database, MigrationVersion target) {
		return Flyway.configure().dataSource(database.getJdbcUrl(), database.getUsername(), database.getPassword())
				.target(target).load();
	}

}
