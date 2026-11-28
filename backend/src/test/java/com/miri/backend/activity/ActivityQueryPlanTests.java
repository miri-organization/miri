package com.miri.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.recruitment.RecruitmentFixture;

/**
 * 내 활동 쿼리가 새 인덱스 없이 기존 인덱스를 쓰는지 EXPLAIN으로 확인한다(공지·내 활동 정책 4.5).
 * 옵티마이저는 커밋된 행과 통계로 계획을 세우므로, 데이터를 커밋하고 ANALYZE TABLE로 통계를 갱신한 뒤 본다.
 * 롤백되는 테스트 안에서는 통계가 빈 테이블 기준이라 실제와 다른 계획이 나온다. SQL은 JPQL과 같은 모양으로 쓴다.
 *
 * <pre>
 * 담당자 20명 × 모집 30개 = 600개, 참여 회원 40명 × 다른 담당자의 모집 10개 = 참여 400개
 * </pre>
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ActivityQueryPlanTests {

	private static final String ONGOING = "('OPEN', 'CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED')";

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private RecruitmentFixture fixture;

	private long hostId;

	private long memberId;

	@BeforeEach
	void setUp() {
		fixture = new RecruitmentFixture(jdbcTemplate);
		fixture.cafes().cafe(1, "테스트카페", null, 0, true);
		List<Long> hosts = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			hosts.add(fixture.member("host" + i + "@example.com", "host" + i));
		}
		List<Object[]> recruitments = new ArrayList<>();
		for (long host : hosts) {
			for (int i = 0; i < 30; i++) {
				recruitments.add(new Object[] { host, i % 4 == 0 ? "COMPLETED" : "CLOSED" });
			}
		}
		jdbcTemplate.batchUpdate("INSERT INTO recruitment (host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, status, closed_at, purchase_started_at, confirmed_at, "
				+ "completed_at, created_at, updated_at) VALUES (?, 1, '제목', '장소', '2026-12-01 05:30:00', "
				+ "'2026-12-01 06:00:00', 6, 0, ?, '2026-12-01 05:30:00', IF(?, '2026-12-01 05:40:00', NULL), "
				+ "IF(?, '2026-12-01 05:50:00', NULL), IF(?, '2026-12-01 06:00:00', NULL), UTC_TIMESTAMP(6), "
				+ "UTC_TIMESTAMP(6))", recruitments.stream().map(row -> {
					boolean completed = row[1].equals("COMPLETED");
					return new Object[] { row[0], row[1], completed, completed, completed };
				}).toList());
		List<Long> ids = jdbcTemplate.queryForList("SELECT id FROM recruitment ORDER BY id", Long.class);
		List<Object[]> participations = new ArrayList<>();
		for (int m = 0; m < 40; m++) {
			long member = fixture.member("m" + m + "@example.com", "m" + m);
			for (int k = 0; k < 10; k++) {
				participations.add(new Object[] { ids.get((m * 37 + k * 59) % ids.size()), member });
			}
			if (m == 0) {
				memberId = member;
			}
		}
		jdbcTemplate.batchUpdate("INSERT IGNORE INTO participation (recruitment_id, member_id, created_at, updated_at) "
				+ "VALUES (?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", participations);
		hostId = hosts.getFirst();
		jdbcTemplate.execute("ANALYZE TABLE member, cafe, recruitment, participation");
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 작성한 모집: 담당자의 행만 idx_recruitment_host로 읽는다.
	@Test
	void readsHostedRecruitmentsByHostIndex() {
		List<Map<String, Object>> plan = explain("""
				SELECT r.* FROM recruitment r JOIN member m ON m.id = r.host_id JOIN cafe c ON c.id = r.cafe_id
				WHERE r.host_id = ? AND r.status IN %s ORDER BY r.deadline_at, r.id LIMIT 21
				""".formatted(ONGOING), hostId);

		assertThat(row(plan, "r")).containsEntry("key", "idx_recruitment_host");
		assertNoFullScan(plan);
	}

	@Test
	void countsHostedRecruitmentsByHostIndex() {
		List<Map<String, Object>> plan = explain(
				"SELECT r.status, COUNT(*) FROM recruitment r WHERE r.host_id = ? GROUP BY r.status", hostId);

		assertThat(row(plan, "r")).containsEntry("key", "idx_recruitment_host");
		assertNoFullScan(plan);
	}

	// 참여한 모집: 내 참여를 idx_participation_member로 찾고 모집은 PK로 읽는다.
	@Test
	void readsJoinedRecruitmentsByMemberIndex() {
		List<Map<String, Object>> plan = explain("""
				SELECT r.* FROM recruitment r JOIN member m ON m.id = r.host_id JOIN cafe c ON c.id = r.cafe_id
				WHERE r.status IN %s AND r.host_id <> ?
				AND r.id IN (SELECT p.recruitment_id FROM participation p WHERE p.member_id = ?)
				ORDER BY r.deadline_at, r.id LIMIT 21
				""".formatted(ONGOING), memberId, memberId);

		assertJoinedPlan(plan);
	}

	@Test
	void countsJoinedRecruitmentsByMemberIndex() {
		List<Map<String, Object>> plan = explain("""
				SELECT r.status, COUNT(*) FROM recruitment r WHERE r.host_id <> ?
				AND r.id IN (SELECT p.recruitment_id FROM participation p WHERE p.member_id = ?) GROUP BY r.status
				""", memberId, memberId);

		assertJoinedPlan(plan);
	}

	private void assertJoinedPlan(List<Map<String, Object>> plan) {
		assertThat(row(plan, "p")).containsEntry("key", "idx_participation_member");
		assertThat(row(plan, "r")).containsEntry("key", "PRIMARY");
		assertNoFullScan(plan);
	}

	private static Map<String, Object> row(List<Map<String, Object>> plan, String table) {
		return plan.stream().filter(row -> table.equals(row.get("table"))).findFirst().orElseThrow();
	}

	/** 모집과 참여 테이블을 전체 스캔하지 않는다. 카페·회원은 PK 조회다. */
	private static void assertNoFullScan(List<Map<String, Object>> plan) {
		assertThat(plan).filteredOn(row -> "r".equals(row.get("table")) || "p".equals(row.get("table")))
				.allSatisfy(row -> assertThat(row.get("type")).isNotEqualTo("ALL"));
	}

	private List<Map<String, Object>> explain(String sql, Object... args) {
		List<Map<String, Object>> plan = jdbcTemplate.queryForList("EXPLAIN " + sql, args);
		// 실행 계획은 보고와 문서에 쓰려고 남긴다.
		plan.forEach(row -> System.out.println("[EXPLAIN] " + row));
		return plan;
	}

}
