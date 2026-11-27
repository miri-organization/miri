package com.miri.backend.participation;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.miri.backend.TestcontainersConfiguration;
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

}
