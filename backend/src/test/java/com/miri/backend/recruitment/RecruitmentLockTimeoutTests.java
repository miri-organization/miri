package com.miri.backend.recruitment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 잠금 대기 초과의 실제 예외 변환을 확인한다. 이 테스트 컨텍스트의 연결만 대기 시간을 1초로 줄인다(기본 50초).
 */
@SpringBootTest(properties = "spring.datasource.hikari.connection-init-sql=SET SESSION innodb_lock_wait_timeout = 1")
@Import(TestcontainersConfiguration.class)
class RecruitmentLockTimeoutTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private RecruitmentRepository recruitmentRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private final ExecutorService executor = Executors.newSingleThreadExecutor();

	private RecruitmentFixture fixture;

	private long hostId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("kim@example.com", "kim");
		fixture.cafes().cafe(1, "가천커피", null, 0, true);
		OffsetDateTime deadline = NOW.plusSeconds(1800).atOffset(ZoneOffset.ofHours(9));
		recruitmentId = recruitmentService
				.create(hostId, new RecruitmentRequest("제목", 1L, "장소", deadline, deadline.plusMinutes(30), 6))
				.recruitmentId();
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	@Test
	void convertsLockWaitTimeoutToServiceUnavailable() throws Exception {
		CountDownLatch release = RecruitmentLockSupport.holdLock(executor,
				new TransactionTemplate(transactionManager), recruitmentRepository, recruitmentId);
		try {
			assertThatThrownBy(() -> recruitmentService.close(hostId, recruitmentId))
					.isInstanceOf(PessimisticLockingFailureException.class)
					.satisfies(exception -> System.out.println("lock timeout exception: " + exception.getClass()));

			MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
			mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/close").with(csrf())
					.with(authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(hostId),
							null, AuthorityUtils.createAuthorityList("ROLE_USER")))))
					.andExpectAll(
							status().isServiceUnavailable(),
							jsonPath("$.code").value("SERVICE_UNAVAILABLE"),
							jsonPath("$.length()").value(2));
		}
		finally {
			release.countDown();
		}

		assertThat(jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class,
				recruitmentId)).isEqualTo("OPEN");
	}

}
