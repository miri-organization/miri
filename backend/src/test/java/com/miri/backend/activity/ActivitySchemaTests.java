package com.miri.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * V7 공지 컬럼을 실제 MySQL에서 확인한다. 각 테스트는 롤백된다. 내 활동 쿼리의 실행 계획은
 * 통계를 갱신해야 하므로 {@link ActivityQueryPlanTests}에서 따로 확인한다.
 */
@DataJpaTest
@Import(TestcontainersConfiguration.class)
class ActivitySchemaTests {

	private static final String INSERT = "INSERT INTO recruitment (host_id, cafe_id, title, pickup_place, deadline_at, "
			+ "expected_return_at, max_quantity, ordered_quantity, status, notice_body, notice_updated_at, created_at, "
			+ "updated_at) VALUES (?, 1, '제목', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, 'OPEN', ?, ?, "
			+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))";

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
	void appliesV7Migration() {
		List<String> versions = jdbcTemplate.queryForList(
				"SELECT version FROM flyway_schema_history WHERE success = TRUE ORDER BY installed_rank", String.class);

		assertThat(versions).startsWith("1", "2", "3", "4", "5", "6", "7");
	}

	@Test
	void requiresNoticeBodyAndTimeTogether() {
		assertThatCode(() -> jdbcTemplate.update(INSERT, hostId, null, null)).doesNotThrowAnyException();
		assertThatCode(() -> jdbcTemplate.update(INSERT, hostId, "공지", "2026-12-01 05:10:00"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> jdbcTemplate.update(INSERT, hostId, "공지", null)).isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint 'ck_recruitment_notice' is violated");
		assertThatThrownBy(() -> jdbcTemplate.update(INSERT, hostId, null, "2026-12-01 05:10:00"))
				.isInstanceOf(DataAccessException.class)
				.hasMessageContaining("Check constraint 'ck_recruitment_notice' is violated");
	}

	// VARCHAR(500)은 문자 수다. 서버가 코드 포인트 500자까지만 받으므로 길이 초과 오류(500)가 나지 않는다.
	@Test
	void limitsNoticeToFiveHundredCharacters() {
		assertThatCode(() -> jdbcTemplate.update(INSERT, hostId, "☕".repeat(500), "2026-12-01 05:10:00"))
				.doesNotThrowAnyException();
		assertThatThrownBy(() -> jdbcTemplate.update(INSERT, hostId, "가".repeat(501), "2026-12-01 05:10:00"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("Data too long");
	}

	// 새 인덱스를 만들지 않는다.
	@Test
	void keepsRecruitmentIndexes() {
		List<String> indexes = jdbcTemplate.queryForList("SELECT DISTINCT index_name FROM information_schema.statistics "
				+ "WHERE table_schema = DATABASE() AND table_name = 'recruitment'", String.class);

		assertThat(indexes).containsExactlyInAnyOrder("PRIMARY", "idx_recruitment_status_deadline",
				"idx_recruitment_host", "idx_recruitment_cafe");
	}

}
