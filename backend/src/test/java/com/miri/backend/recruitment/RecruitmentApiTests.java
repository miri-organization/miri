package com.miri.backend.recruitment;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.endsWith;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.Clock;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;

import jakarta.persistence.EntityManagerFactory;

@SpringBootTest(properties = { "spring.jpa.properties.hibernate.generate_statistics=true",
		"spring.jpa.properties.hibernate.session_factory.statement_inspector=com.miri.backend.recruitment.SqlCapture",
		"miri.receipt.cleanup-enabled=false" })
@Import(TestcontainersConfiguration.class)
class RecruitmentApiTests {

	private static final String BASE = "/api/recruitments";

	/** 2026-12-01 14:00 KST */
	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final String DEADLINE = "2026-12-01T14:30:00+09:00";

	private static final String RETURN = "2026-12-01T15:00:00+09:00";

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private Statistics statistics;

	private long kimId;

	private long leeId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		leeId = fixture.member("lee@example.com", "lee");
		fixture.cafes().cafe(1, "가천커피", null, 0, true);
		fixture.cafes().cafe(2, "휴업카페", null, 0, false);
		fixture.cafes().cafe(3, "공학관다방", null, 0, true);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void createsRecruitmentAsHost() throws Exception {
		mockMvc.perform(post(BASE).with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body("  세미나 끝나고 커피  ", 1, " AI공학관 2층 ", DEADLINE, RETURN, 6)))
				.andExpectAll(
						status().isCreated(),
						header().string("Location", endsWith(BASE + "/" + latestId())),
						jsonPath("$.length()").value(21),
						jsonPath("$.notice").value(nullValue()),
						// 결제 설정 기본값(false)에서는 결제 없는 모집이다(Task 9, 결제 정책 2장).
						jsonPath("$.paymentRequired").value(false),
						jsonPath("$.purchaseStartedAt").value(nullValue()),
						jsonPath("$.confirmedAt").value(nullValue()),
						jsonPath("$.completedAt").value(nullValue()),
						jsonPath("$.title").value("세미나 끝나고 커피"),
						jsonPath("$.cafe.cafeId").value(1),
						jsonPath("$.cafe.name").value("가천커피"),
						jsonPath("$.cafe.active").value(true),
						jsonPath("$.pickupPlace").value("AI공학관 2층"),
						jsonPath("$.deadlineAt").value("2026-12-01T05:30:00Z"),
						jsonPath("$.expectedReturnAt").value("2026-12-01T06:00:00Z"),
						jsonPath("$.maxQuantity").value(6),
						jsonPath("$.orderedQuantity").value(0),
						jsonPath("$.remainingQuantity").value(6),
						jsonPath("$.status").value("OPEN"),
						jsonPath("$.hostNickname").value("kim"),
						jsonPath("$.viewerRole").value("HOST"),
						jsonPath("$.createdAt").value("2026-12-01T05:00:00Z"),
						jsonPath("$.closedAt").value(nullValue()),
						jsonPath("$.cancelReason").value(nullValue()));

		assertThat(jdbcTemplate.queryForObject("SELECT CAST(deadline_at AS CHAR) FROM recruitment", String.class))
				.isEqualTo("2026-12-01 05:30:00.000000");
	}

	@Test
	void requiresLoginAndCsrfToCreate() throws Exception {
		mockMvc.perform(post(BASE).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body("제목", 1, "장소", DEADLINE, RETURN, 6))).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(post(BASE).with(authenticatedMember(kimId)).contentType(MediaType.APPLICATION_JSON)
				.content(body("제목", 1, "장소", DEADLINE, RETURN, 6))).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"title\":\"제목\"} | INVALID_INPUT",
			"{ | INVALID_INPUT",
			// 오프셋 없는 시각
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_INPUT",
			"{\"title\":\"가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_RECRUITMENT_TITLE",
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\" \",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_PICKUP_PLACE",
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T14:30:00+09:00\",\"maxQuantity\":6} | INVALID_EXPECTED_RETURN",
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":31} | INVALID_MAX_QUANTITY",
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:00:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_DEADLINE",
			"{\"title\":\"제목\",\"cafeId\":1,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-02T14:00:01+09:00\",\"expectedReturnAt\":\"2026-12-02T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_DEADLINE",
			"{\"title\":\"제목\",\"cafeId\":2,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_CAFE",
			"{\"title\":\"제목\",\"cafeId\":999,\"pickupPlace\":\"장소\",\"deadlineAt\":\"2026-12-01T14:30:00+09:00\",\"expectedReturnAt\":\"2026-12-01T15:00:00+09:00\",\"maxQuantity\":6} | INVALID_CAFE" })
	void rejectsInvalidCreateInput(String body, String code) throws Exception {
		mockMvc.perform(post(BASE).with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpectAll(error(400, code));

		assertThat(count()).isZero();
	}

	// 숫자는 JSON 정수만, 시각은 오프셋이 있는 ISO-8601 문자열만 받는다. 형식 변환으로 다른 값이 되지 않아야 한다.
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"maxQuantity | 30.9", "maxQuantity | 30.0", "maxQuantity | \"30\"", "maxQuantity | true",
			"maxQuantity | 99999999999", "cafeId | 1.0", "cafeId | \"1\"", "cafeId | true",
			"deadlineAt | 1796103000", "deadlineAt | 1796103000.5", "deadlineAt | \"2026-12-01T14:30:00\"",
			"deadlineAt | \"2026-12-01\"", "expectedReturnAt | 1796104800", "expectedReturnAt | \"2026-12-01T15:00:00\"" })
	void rejectsMalformedJsonValuesOnCreate(String field, String rawValue) throws Exception {
		mockMvc.perform(post(BASE).with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(rawBody(field, rawValue))).andExpectAll(error(400, "INVALID_INPUT"));

		assertThat(count()).isZero();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"maxQuantity | 30.9", "maxQuantity | 30.0", "maxQuantity | \"30\"", "maxQuantity | true",
			"cafeId | \"3\"", "deadlineAt | 1796103000", "deadlineAt | \"2026-12-01T14:30:00\"",
			"expectedReturnAt | \"2026-12-01T15:00:00\"" })
	void rejectsMalformedJsonValuesOnUpdateWithoutChanges(String field, String rawValue) throws Exception {
		long id = create(kimId, 1);

		mockMvc.perform(update(id, rawBody(field, rawValue)).with(asActor(kimId))).andExpectAll(error(400, "INVALID_INPUT"));

		assertThat(jdbcTemplate.queryForMap("SELECT title, cafe_id, max_quantity, CAST(deadline_at AS CHAR) AS deadline "
				+ "FROM recruitment WHERE id = ?", id)).containsEntry("title", "제목").containsEntry("cafe_id", 1L)
				.containsEntry("max_quantity", 6).containsEntry("deadline", "2026-12-01 05:30:00.000000");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"2026-12-01T05:30:00Z | 2026-12-01T06:00:00Z",
			"2026-12-01T14:30:00+09:00 | 2026-12-01T15:00:00+09:00",
			"2026-12-01T05:30:00.000Z | 2026-12-01T06:00:00+00:00" })
	void acceptsJsonIntegersAndOffsetDateTimes(String deadline, String expectedReturn) throws Exception {
		mockMvc.perform(post(BASE).with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body("제목", 1, "장소", deadline, expectedReturn, 30))).andExpectAll(
						status().isCreated(),
						jsonPath("$.maxQuantity").value(30),
						jsonPath("$.deadlineAt").value("2026-12-01T05:30:00Z"),
						jsonPath("$.expectedReturnAt").value("2026-12-01T06:00:00Z"));
	}

	// 정책 12.4: 현재 시각과 무관한 입력 → 마감 시각 → 카페 순으로 첫 오류만 반환한다.
	@Test
	void reportsFirstErrorInValidationOrder() throws Exception {
		String pastDeadline = "2026-12-01T13:00:00+09:00";
		assertCreateFails(body("", 2, "장소", pastDeadline, "2026-12-01T14:00:00+09:00", 6), "INVALID_RECRUITMENT_TITLE");
		assertCreateFails(body("제목", 2, "장소", pastDeadline, pastDeadline, 6), "INVALID_EXPECTED_RETURN");
		assertCreateFails(body("제목", 2, "장소", pastDeadline, "2026-12-01T14:00:00+09:00", 6), "INVALID_DEADLINE");
	}

	@Test
	void showsDetailWithViewerRole() throws Exception {
		long id = create(kimId, 1);

		mockMvc.perform(get(BASE + "/" + id).with(expectActor("guest")))
				.andExpectAll(status().isOk(), jsonPath("$.viewerRole").value("GUEST"));
		mockMvc.perform(get(BASE + "/" + id).with(asActor(leeId))).andExpect(jsonPath("$.viewerRole").value("MEMBER"));
		mockMvc.perform(get(BASE + "/" + id).with(asActor(kimId))).andExpect(jsonPath("$.viewerRole").value("HOST"));
		mockMvc.perform(get(BASE + "/999999").with(expectActor("guest"))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		mockMvc.perform(get(BASE + "/abc").with(expectActor("guest"))).andExpectAll(error(400, "INVALID_INPUT"));
	}

	// 조회는 상태를 저장하지 않는다.
	@Test
	void showsTimeCloseWithoutSavingIt() throws Exception {
		long id = create(kimId, 1);
		CLOCK.set(Instant.parse("2026-12-01T05:30:00Z"));

		mockMvc.perform(get(BASE + "/" + id).with(expectActor("guest"))).andExpectAll(
				jsonPath("$.status").value("CLOSED"),
				jsonPath("$.closedAt").value("2026-12-01T05:30:00Z"));

		assertThat(storedStatus(id)).isEqualTo("OPEN");
		assertThat(jdbcTemplate.queryForObject("SELECT closed_at FROM recruitment WHERE id = ?", Object.class, id))
				.isNull();
	}

	@Test
	void listsOpenAndOngoingRecruitments() throws Exception {
		long later = create(kimId, 1, "2026-12-01T14:50:00+09:00");
		long sooner = create(kimId, 3, "2026-12-01T14:20:00+09:00");
		long inactiveCafe = create(leeId, 3, "2026-12-01T14:40:00+09:00");
		long timeClosed = create(kimId, 1, "2026-12-01T14:10:00+09:00");
		long manuallyClosed = create(kimId, 1, "2026-12-01T14:45:00+09:00");
		long cancelled = create(kimId, 1, "2026-12-01T14:35:00+09:00");
		close(manuallyClosed);
		cancel(cancelled);
		fixture.setCafeActive(3, false);
		CLOCK.set(Instant.parse("2026-12-01T05:15:00Z"));

		// R12: 판매 중단 카페의 모집은 open에서 빠진다. ongoing은 카페와 무관하다.
		mockMvc.perform(get(BASE)).andExpectAll(
				status().isOk(),
				jsonPath("$.items[*].recruitmentId").value(contains((int) later)),
				jsonPath("$.items[0].length()").value(11),
				jsonPath("$.page").value(0),
				jsonPath("$.size").value(20),
				jsonPath("$.hasNext").value(false));
		mockMvc.perform(get(BASE).param("scope", "ongoing")).andExpectAll(
				jsonPath("$.items[*].recruitmentId").value(contains((int) timeClosed, (int) manuallyClosed)),
				jsonPath("$.items[0].status").value("CLOSED"));

		// 판매 중단 카페의 기존 모집도 상세 조회와 취소는 막지 않는다(CAT-06).
		mockMvc.perform(get(BASE + "/" + inactiveCafe).with(expectActor("guest"))).andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("OPEN"),
				jsonPath("$.cafe.active").value(false));
		mockMvc.perform(post(BASE + "/" + inactiveCafe + "/cancel").with(asActor(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"카페 휴무\"}"))
				.andExpect(jsonPath("$.status").value("CANCELLED"));
		assertThat(sooner).isPositive();
	}

	@Test
	void pagesByDeadlineThenId() throws Exception {
		long first = create(kimId, 1, "2026-12-01T14:20:00+09:00");
		long second = create(kimId, 1, "2026-12-01T14:20:00+09:00");
		long third = create(kimId, 1, "2026-12-01T14:10:00+09:00");

		mockMvc.perform(get(BASE).param("size", "2")).andExpectAll(
				jsonPath("$.items[*].recruitmentId").value(contains((int) third, (int) first)),
				jsonPath("$.hasNext").value(true));
		mockMvc.perform(get(BASE).param("size", "2").param("page", "1")).andExpectAll(
				jsonPath("$.items[*].recruitmentId").value(contains((int) second)),
				jsonPath("$.hasNext").value(false));
	}

	@ParameterizedTest
	@CsvSource({ "scope, closed", "page, -1", "size, 0", "size, 51", "page, abc", "page, 2147483647" })
	void rejectsInvalidListParameters(String name, String value) throws Exception {
		mockMvc.perform(get(BASE).param(name, value)).andExpectAll(error(400, "INVALID_INPUT"));
	}

	@Test
	void updatesAsHostIncludingCafeChange() throws Exception {
		long id = create(kimId, 1);

		mockMvc.perform(update(id, body("새 제목", 3, "새 장소", "2026-12-01T15:00:00+09:00",
				"2026-12-01T16:00:00+09:00", 30)).with(asActor(kimId))).andExpectAll(
						status().isOk(),
						jsonPath("$.title").value("새 제목"),
						jsonPath("$.cafe.cafeId").value(3),
						jsonPath("$.pickupPlace").value("새 장소"),
						jsonPath("$.deadlineAt").value("2026-12-01T06:00:00Z"),
						jsonPath("$.maxQuantity").value(30));
	}

	// R11: 판매 중단 카페의 OPEN 모집도 카페를 그대로 두면 수정할 수 있다. 다른 판매 중단 카페로는 바꿀 수 없다.
	@Test
	void checksCafeOnlyWhenChanged() throws Exception {
		long id = create(kimId, 1);
		fixture.setCafeActive(1, false);

		mockMvc.perform(update(id, body("새 제목", 1, "장소", DEADLINE, RETURN, 6)).with(asActor(kimId)))
				.andExpect(status().isOk());
		mockMvc.perform(update(id, body("새 제목", 2, "장소", DEADLINE, RETURN, 6)).with(asActor(kimId)))
				.andExpectAll(error(400, "INVALID_CAFE"));
	}

	@Test
	void allowsOnlyHostToChangeRecruitment() throws Exception {
		long id = create(kimId, 1);
		String body = body("남의 글", 1, "장소", DEADLINE, RETURN, 6);

		mockMvc.perform(update(id, body).with(asActor(leeId))).andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(update(id, body)).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(update(999999, body).with(asActor(kimId))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));
		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(leeId)).with(csrf()))
				.andExpectAll(error(403, "ACCESS_DENIED"));
		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(leeId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"사유\"}"))
				.andExpectAll(error(403, "ACCESS_DENIED"));

		mockMvc.perform(get(BASE + "/" + id).with(expectActor("guest"))).andExpectAll(jsonPath("$.title").value("제목"),
				jsonPath("$.status").value("OPEN"));
	}

	// 지난 마감은 연장으로 다시 열 수 없다. 거부된 요청은 저장하지 않는다.
	@Test
	void rejectsUpdateAfterDeadline() throws Exception {
		long id = create(kimId, 1);
		CLOCK.set(Instant.parse("2026-12-01T05:30:00Z"));

		mockMvc.perform(update(id, body("연장", 1, "장소", "2026-12-01T15:30:00+09:00", "2026-12-01T16:00:00+09:00", 6))
				.with(asActor(kimId))).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));

		assertThat(storedStatus(id)).isEqualTo("OPEN");
		assertThat(jdbcTemplate.queryForObject("SELECT title FROM recruitment WHERE id = ?", String.class, id))
				.isEqualTo("제목");
	}

	@Test
	void validatesDeadlineAgainstTimeAfterLock() throws Exception {
		long id = create(kimId, 1);
		CLOCK.advance(Duration.ofMinutes(20));

		// 잠금 뒤 현재 시각(05:20Z) 기준: 현재 시각 + 24시간을 1초 넘는다.
		mockMvc.perform(update(id, body("제목", 1, "장소", "2026-12-02T14:20:01+09:00", "2026-12-02T15:00:00+09:00", 6))
				.with(asActor(kimId))).andExpectAll(error(400, "INVALID_DEADLINE"));
		mockMvc.perform(update(id, body("제목", 1, "장소", "2026-12-02T14:20:00+09:00", "2026-12-02T15:00:00+09:00", 6))
				.with(asActor(kimId))).andExpect(status().isOk());
		mockMvc.perform(update(id, body("제목", 1, "장소", "2026-12-01T14:20:00+09:00", RETURN, 6)).with(asActor(kimId)))
				.andExpectAll(error(400, "INVALID_DEADLINE"));
	}

	@Test
	void closesManuallyOnlyOnce() throws Exception {
		long id = create(kimId, 1);
		CLOCK.set(Instant.parse("2026-12-01T05:10:00.123456Z"));

		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(kimId)).with(csrf())).andExpectAll(
				status().isOk(),
				jsonPath("$.status").value("CLOSED"),
				jsonPath("$.closedAt").value("2026-12-01T05:10:00.123456Z"),
				jsonPath("$.deadlineAt").value("2026-12-01T05:30:00Z"));
		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(kimId)).with(csrf()))
				.andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
	}

	// R6: 시간 마감 뒤의 마감 요청은 409이며 상태를 저장하지 않는다.
	@Test
	void rejectsCloseAfterTimeCloseWithoutSaving() throws Exception {
		long id = create(kimId, 1);
		CLOCK.set(Instant.parse("2026-12-01T05:30:00Z"));

		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(kimId)).with(csrf()))
				.andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));

		assertThat(storedStatus(id)).isEqualTo("OPEN");
	}

	@Test
	void cancelsAndShowsReasonOnlyToHost() throws Exception {
		long id = create(kimId, 1);

		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\" 카페 휴무\\r\\n죄송합니다 \"}"))
				.andExpectAll(
						status().isOk(),
						jsonPath("$.status").value("CANCELLED"),
						jsonPath("$.cancelReason").value("카페 휴무\n죄송합니다"),
						jsonPath("$.cancelledAt").value("2026-12-01T05:00:00Z"),
						jsonPath("$.closedAt").value(nullValue()));

		mockMvc.perform(get(BASE + "/" + id).with(expectActor("guest"))).andExpect(jsonPath("$.cancelReason").value(nullValue()));
		mockMvc.perform(get(BASE + "/" + id).with(asActor(leeId))).andExpect(jsonPath("$.cancelReason").value(nullValue()));
		mockMvc.perform(get(BASE + "/" + id).with(asActor(kimId)))
				.andExpect(jsonPath("$.cancelReason").value("카페 휴무\n죄송합니다"));
		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"다시\"}"))
				.andExpectAll(error(409, "RECRUITMENT_CANNOT_BE_CANCELLED"));
	}

	@Test
	void recordsTimeCloseWhenCancellingAfterDeadline() throws Exception {
		long id = create(kimId, 1);
		CLOCK.set(Instant.parse("2026-12-01T05:40:00Z"));

		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"사유\"}")).andExpectAll(
						jsonPath("$.status").value("CANCELLED"),
						jsonPath("$.closedAt").value("2026-12-01T05:30:00Z"),
						jsonPath("$.cancelledAt").value("2026-12-01T05:40:00Z"));
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "{\"reason\":\"\"} | INVALID_CANCEL_REASON",
			"{\"reason\":\"사유\\t\"} | INVALID_CANCEL_REASON", "{} | INVALID_INPUT" })
	void rejectsInvalidCancelReason(String body, String code) throws Exception {
		long id = create(kimId, 1);

		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)).andExpectAll(error(400, code));

		assertThat(storedStatus(id)).isEqualTo("OPEN");
	}

	@Test
	void runsSingleQueryForListAndDetail() throws Exception {
		long id = create(kimId, 1);
		create(leeId, 3);

		assertThat(statementsFor(get(BASE))).isEqualTo(1);
		assertThat(statementsFor(get(BASE).param("scope", "ongoing"))).isEqualTo(1);
		assertThat(statementsFor(get(BASE + "/" + id).with(expectActor("guest")))).isEqualTo(1);
	}

	// MySQL의 FOR UPDATE는 조인한 회원·카페 행까지 잠그므로 잠금 조회는 모집 테이블만 읽어야 한다.
	@Test
	void locksRecruitmentRowWithoutJoins() throws Exception {
		long id = create(kimId, 1);
		SqlCapture.clear();

		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(kimId)).with(csrf())).andExpect(status().isOk());

		assertThat(SqlCapture.statements()).filteredOn(sql -> sql.contains("for update")).singleElement()
				.asString().startsWith("select").doesNotContain("join").contains("from recruitment");
		assertThat(SqlCapture.statements().getFirst()).contains("for update");
	}

	private long create(long hostId, long cafeId) throws Exception {
		return create(hostId, cafeId, DEADLINE);
	}

	private long create(long hostId, long cafeId, String deadline) throws Exception {
		String response = mockMvc.perform(post(BASE).with(asActor(hostId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body("제목", cafeId, "장소", deadline, RETURN, 6))).andExpect(status().isCreated())
				.andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(response, "$.recruitmentId")).longValue();
	}

	private void close(long id) throws Exception {
		mockMvc.perform(post(BASE + "/" + id + "/close").with(asActor(kimId)).with(csrf())).andExpect(status().isOk());
	}

	private void cancel(long id) throws Exception {
		mockMvc.perform(post(BASE + "/" + id + "/cancel").with(asActor(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"사유\"}")).andExpect(status().isOk());
	}

	private void assertCreateFails(String body, String code) throws Exception {
		mockMvc.perform(post(BASE).with(asActor(kimId)).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpectAll(error(400, code));
	}

	private static MockHttpServletRequestBuilder update(long id, String body) {
		return put(BASE + "/" + id).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	private long statementsFor(MockHttpServletRequestBuilder request) throws Exception {
		statistics.clear();
		mockMvc.perform(request).andExpect(status().isOk());
		return statistics.getPrepareStatementCount();
	}
	private static String body(String title, long cafeId, String place, String deadline, String expectedReturn,
			int maxQuantity) {
		return "{\"title\":\"%s\",\"cafeId\":%d,\"pickupPlace\":\"%s\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":%d}"
				.formatted(title, cafeId, place, deadline, expectedReturn, maxQuantity);
	}

	/** 정상 요청에서 한 필드만 원시 JSON 값으로 바꾼다. */
	private static String rawBody(String field, String rawValue) {
		java.util.Map<String, String> values = new java.util.LinkedHashMap<>();
		values.put("title", "\"제목\"");
		values.put("cafeId", "1");
		values.put("pickupPlace", "\"장소\"");
		values.put("deadlineAt", "\"" + DEADLINE + "\"");
		values.put("expectedReturnAt", "\"" + RETURN + "\"");
		values.put("maxQuantity", "6");
		values.put(field, rawValue);
		StringBuilder json = new StringBuilder("{");
		values.forEach((key, value) -> json.append(json.length() > 1 ? "," : "").append('"').append(key).append("\":")
				.append(value));
		return json.append('}').toString();
	}

	private long latestId() {
		Long id = jdbcTemplate.queryForObject("SELECT MAX(id) FROM recruitment", Long.class);
		return id == null ? 0 : id;
	}

	private String storedStatus(long id) {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, id);
	}

	private int count() {
		Integer count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM recruitment", Integer.class);
		return count == null ? 0 : count;
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
