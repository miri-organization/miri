package com.miri.backend;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.mysql.MySQLContainer;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class TestDatabaseEnvironmentTests {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MySQLContainer mysqlContainer;

	@Test
	void usesTestcontainersDatabase() throws SQLException {
		String containerAddress = "jdbc:mysql://%s:%d/miri_test"
				.formatted(mysqlContainer.getHost(), mysqlContainer.getMappedPort(MySQLContainer.MYSQL_PORT));

		try (Connection connection = dataSource.getConnection()) {
			assertThat(connection.getMetaData().getURL()).startsWith(containerAddress);
		}
		assertThat(jdbcTemplate.queryForObject("SELECT DATABASE()", String.class)).isEqualTo("miri_test");
		assertThat(jdbcTemplate.queryForObject("SELECT VERSION()", String.class)).isEqualTo("8.4.13");
	}

	@Test
	void appliesFlywayMigrations() {
		List<String> appliedVersions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = 1", String.class);
		List<String> tables = jdbcTemplate.queryForList(
				"SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()", String.class);

		assertThat(appliedVersions).contains("1", "2");
		assertThat(tables).contains("member", "local_credential");
	}

}
