package com.miri.backend.payment;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.ExpectedActorRequests;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;

/**
 * 결제 설정을 켜면 새 모집이 결제 필수가 되고, 기존 모집은 생성 시점 값을 유지한다(결제 정책 2장, D3).
 * 설정이 꺼진 기본 동작은 {@code RecruitmentApiTests}가 확인한다.
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PaymentRequiredRecruitmentApiTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long kimId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		fixture.cafes().cafe(1, "가천커피", null, 0, true);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void createsPaymentRequiredRecruitmentWhenEnabled() throws Exception {
		String body = mockMvc.perform(post("/api/recruitments").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"title":"결제 모집","cafeId":1,"pickupPlace":"AI공학관","deadlineAt":"2026-12-01T14:30:00+09:00",
						"expectedReturnAt":"2026-12-01T15:00:00+09:00","maxQuantity":6}"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.paymentRequired").value(true))
				.andReturn().getResponse().getContentAsString();
		long id = ((Number) JsonPath.read(body, "$.recruitmentId")).longValue();

		assertThat(jdbcTemplate.queryForObject("SELECT payment_required FROM recruitment WHERE id = ?", Boolean.class,
				id)).isTrue();
		mockMvc.perform(get("/api/recruitments/" + id).with(ExpectedActorRequests.expectActor("guest")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.paymentRequired").value(true));
	}

	// 설정을 켜도 이미 만든 결제 없는 모집은 그대로다(생성 시점 고정, 하위 호환).
	@Test
	void keepsExistingRecruitmentWithoutPayment() throws Exception {
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, status, created_at, updated_at) VALUES (900, ?, 1, "
				+ "'기존 모집', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, 'OPEN', UTC_TIMESTAMP(6), "
				+ "UTC_TIMESTAMP(6))", kimId);

		mockMvc.perform(get("/api/recruitments/900").with(ExpectedActorRequests.expectActor("guest")))
				.andExpect(status().isOk()).andExpect(jsonPath("$.paymentRequired").value(false));
	}

}
