package com.miri.backend.participation;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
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
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

import jakarta.persistence.EntityManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * 참여·품목·옵션 INSERT가 실제로 실행된 뒤 실패해도 전체가 롤백되는지 확인한다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ParticipationRollbackTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@MockitoSpyBean
	private ParticipationRepository participationRepository;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private TransactionTemplate transactionTemplate;

	private RecruitmentFixture fixture;

	private long memberId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		long hostId = fixture.member("kim@example.com", "kim");
		memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		OffsetDateTime deadline = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");
		recruitmentId = recruitmentService
				.create(hostId, new RecruitmentRequest("제목", 1L, "장소", deadline, deadline.plusMinutes(30), 6))
				.recruitmentId();
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	// 기존 주문 교체: 수량 변경(UPDATE), 품목 삭제(DELETE), 새 품목(INSERT)을 flush한 뒤 실패하면 모두 원래대로다.
	@Test
	void restoresPreviousOrderWhenReplaceFailsAfterFlush() {
		participationService.replaceMyOrder(memberId, recruitmentId,
				request(order(item(100, 2, 5000, 5010), item(101, 1))));
		jdbcTemplate.update("UPDATE menu SET base_price = 1800 WHERE id = 100");
		List<Map<String, Object>> before = snapshot();
		doAnswer(invocation -> {
			entityManager.flush();
			assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_item", Integer.class))
					.as("flush 후 품목 행").isEqualTo(2);
			assertThat(jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?",
					Integer.class, recruitmentId)).as("flush 후 주문 수량").isEqualTo(4);
			throw new IllegalStateException("flush 이후 실패");
		}).when(participationRepository).flush();

		assertThatThrownBy(() -> participationService.replaceMyOrder(memberId, recruitmentId,
				request(order(item(100, 3, 5010, 5000), item(100, 1, 5001))))).isInstanceOf(IllegalStateException.class);

		assertThat(snapshot()).isEqualTo(before);
	}

	@Test
	void rollsBackExecutedInsertsAndQuantityOnFailure() {
		// flush로 참여·품목·옵션 INSERT와 주문 수량 UPDATE를 실제로 실행한 뒤 실패시킨다.
		// JdbcTemplate은 같은 트랜잭션의 연결을 쓰므로 아직 커밋되지 않은 행을 볼 수 있다.
		// Repository 프록시는 인터페이스라 실제 메서드를 부를 수 없으므로 같은 트랜잭션의 EntityManager로 flush한다.
		doAnswer(invocation -> {
			entityManager.flush();
			assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_item_option", Integer.class))
					.as("flush 후 옵션 행").isEqualTo(2);
			assertThat(jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?",
					Integer.class, recruitmentId)).as("flush 후 주문 수량").isEqualTo(3);
			throw new IllegalStateException("flush 이후 실패");
		}).when(participationRepository).flush();
		OrderRequest request = jsonMapper.readValue(order(item(100, 2, 5000, 5010), item(101, 1)), OrderRequest.class);

		assertThatThrownBy(() -> participationService.replaceMyOrder(memberId, recruitmentId, request))
				.isInstanceOf(IllegalStateException.class);

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_item", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM order_item_option", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitmentId)).isZero();
	}

	// 바깥 트랜잭션에 합류해 호출하면 잘못된 주문 입력도 기존 @Transactional처럼 그 트랜잭션을 롤백 전용으로 만든다.
	// 호출자가 예외를 잡고 커밋해도 앞선 변경은 남지 않는다. 입력 검증은 모집글 잠금 전이므로 오류 코드도 그대로다.
	@Test
	void invalidOrderInputMarksOuterTransactionRollbackOnly() {
		String title = jdbcTemplate.queryForObject("SELECT title FROM recruitment WHERE id = ?", String.class,
				recruitmentId);

		assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
			jdbcTemplate.update("UPDATE recruitment SET title = '선행 변경' WHERE id = ?", recruitmentId);
			assertThatThrownBy(() -> participationService.replaceMyOrder(memberId, recruitmentId,
					request(order(item(101, 0))))).isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_ORDER_ITEMS));
			assertThatThrownBy(() -> participationService.replaceMyOrder(memberId, recruitmentId,
					request(order(item(100, 1, 5000, 5000))))).isInstanceOfSatisfying(BusinessException.class,
							e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_MENU_OPTION));
		})).isInstanceOf(UnexpectedRollbackException.class);

		assertThat(jdbcTemplate.queryForObject("SELECT title FROM recruitment WHERE id = ?", String.class,
				recruitmentId)).isEqualTo(title);
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation", Integer.class)).isZero();
	}

	private OrderRequest request(String json) {
		return jsonMapper.readValue(json, OrderRequest.class);
	}

	/** 참여·품목(스냅샷과 수정 시각 포함)·옵션 스냅샷·모집 주문 수량 전체. */
	private List<Map<String, Object>> snapshot() {
		List<Map<String, Object>> rows = new ArrayList<>();
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM participation ORDER BY id"));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM order_item ORDER BY id"));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM order_item_option ORDER BY order_item_id, menu_option_id"));
		rows.addAll(jdbcTemplate.queryForList("SELECT id, ordered_quantity, updated_at FROM recruitment"));
		return rows;
	}

}
