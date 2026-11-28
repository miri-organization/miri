package com.miri.backend.participation;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Map;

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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.CafeMenuFixture;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.SqlCapture;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
		+ "com.miri.backend.recruitment.SqlCapture")
@Import(TestcontainersConfiguration.class)
class ParticipationApiTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private RecruitmentService recruitmentService;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	private long kimId;

	private long leeId;

	private long parkId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		kimId = fixture.member("kim@example.com", "kim");
		leeId = fixture.member("lee@example.com", "lee");
		parkId = fixture.member("park@example.com", "park");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(kimId, request("장소", DEADLINE, 1L, 6)).recruitmentId();
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void createsParticipationWithServerCalculatedPrices() throws Exception {
		// 클라이언트가 보낸 가격과 이름은 무시한다.
		String body = "{\"items\":[{\"menuId\":100,\"optionIds\":[5010,5001],\"quantity\":2,\"unitPrice\":1,"
				+ "\"menuName\":\"공짜\"}," + item(101, 1) + "]}";

		putOrder(leeId, body).andExpectAll(
				status().isOk(),
				jsonPath("$.recruitmentId").value(recruitmentId),
				jsonPath("$.items.length()").value(2),
				jsonPath("$.items[0].menuId").value(100),
				jsonPath("$.items[0].menuName").value("아메리카노"),
				jsonPath("$.items[0].basePrice").value(1500),
				jsonPath("$.items[0].options[0].optionId").value(5001),
				jsonPath("$.items[0].options[0].groupName").value("온도"),
				jsonPath("$.items[0].options[0].optionName").value("ICE"),
				jsonPath("$.items[0].options[0].extraPrice").value(500),
				jsonPath("$.items[0].options[1].optionId").value(5010),
				jsonPath("$.items[0].unitPrice").value(2500),
				jsonPath("$.items[0].quantity").value(2),
				jsonPath("$.items[0].lineAmount").value(5000),
				jsonPath("$.items[1].menuName").value("크로플"),
				jsonPath("$.items[1].options.length()").value(0),
				jsonPath("$.items[1].unitPrice").value(3000),
				jsonPath("$.totalQuantity").value(3),
				jsonPath("$.expectedAmount").value(8000));

		assertThat(orderedQuantity()).isEqualTo(3);
		assertConsistent();
	}

	// 모집글 행 잠금이 트랜잭션의 첫 SQL이어야 이후 조회가 잠금 뒤의 최신 데이터를 본다.
	@Test
	void locksRecruitmentRowFirst() throws Exception {
		SqlCapture.clear();

		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());

		assertThat(SqlCapture.statements().getFirst()).contains("for update").contains("from recruitment")
				.doesNotContain("join");
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"menuId\":200,\"optionIds\":[],\"quantity\":1} | INVALID_MENU",
			"{\"menuId\":102,\"optionIds\":[],\"quantity\":1} | INVALID_MENU",
			"{\"menuId\":110,\"optionIds\":[],\"quantity\":1} | INVALID_MENU",
			"{\"menuId\":999,\"optionIds\":[],\"quantity\":1} | INVALID_MENU",
			"{\"menuId\":100,\"optionIds\":[5000,5030],\"quantity\":1} | INVALID_MENU_OPTION",
			"{\"menuId\":100,\"optionIds\":[5000,5012],\"quantity\":1} | INVALID_MENU_OPTION",
			"{\"menuId\":100,\"optionIds\":[5000,5000],\"quantity\":1} | INVALID_MENU_OPTION",
			"{\"menuId\":101,\"optionIds\":[5000],\"quantity\":1} | INVALID_MENU_OPTION",
			"{\"menuId\":100,\"optionIds\":[],\"quantity\":1} | INVALID_OPTION_SELECTION",
			"{\"menuId\":100,\"optionIds\":[5000,5001],\"quantity\":1} | INVALID_OPTION_SELECTION",
			"{\"menuId\":103,\"optionIds\":[],\"quantity\":1} | INVALID_OPTION_SELECTION",
			"{\"menuId\":101,\"optionIds\":[],\"quantity\":0} | INVALID_ORDER_ITEMS",
			"{\"menuId\":101,\"optionIds\":[],\"quantity\":31} | INVALID_ORDER_ITEMS" })
	void rejectsInvalidItems(String item, String code) throws Exception {
		putOrder(leeId, order(item)).andExpectAll(error(400, code));

		assertNoParticipation();
	}

	@Test
	void rejectsEmptyOrderAndDuplicateCombination() throws Exception {
		putOrder(leeId, order()).andExpectAll(error(400, "INVALID_ORDER_ITEMS"));
		putOrder(leeId, order(item(100, 1, 5000, 5010), item(100, 2, 5010, 5000)))
				.andExpectAll(error(400, "INVALID_ORDER_ITEMS"));

		assertNoParticipation();
	}

	// 숫자는 JSON 정수만 받는다(모집 정책 17장과 같은 방식).
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"{\"items\":[{\"menuId\":101,\"optionIds\":[],\"quantity\":1.5}]}",
			"{\"items\":[{\"menuId\":101,\"optionIds\":[],\"quantity\":1.0}]}",
			"{\"items\":[{\"menuId\":101,\"optionIds\":[],\"quantity\":\"1\"}]}",
			"{\"items\":[{\"menuId\":101,\"optionIds\":[],\"quantity\":true}]}",
			"{\"items\":[{\"menuId\":\"101\",\"optionIds\":[],\"quantity\":1}]}",
			"{\"items\":[{\"menuId\":101.0,\"optionIds\":[],\"quantity\":1}]}",
			"{\"items\":[{\"menuId\":100,\"optionIds\":[\"5000\"],\"quantity\":1}]}",
			"{\"items\":[{\"menuId\":100,\"optionIds\":[5000.0],\"quantity\":1}]}",
			"{\"items\":[{\"menuId\":100,\"optionIds\":[null],\"quantity\":1}]}",
			"{\"items\":[{\"menuId\":101,\"quantity\":1}]}",
			"{\"items\":[{\"optionIds\":[],\"quantity\":1}]}",
			"{\"items\":[null]}",
			"{}" })
	void rejectsMalformedJson(String body) throws Exception {
		putOrder(leeId, body).andExpectAll(error(400, "INVALID_INPUT"));

		assertNoParticipation();
	}

	// P1, P4: 남는 조합은 같은 품목으로 수량만 바뀌고, 빠진 조합은 지워지고, 새 조합은 추가된다.
	@Test
	void replacesWholeOrder() throws Exception {
		long hotId = itemId(putOrder(leeId, order(item(100, 1, 5000), item(101, 1))), 0);

		putOrder(leeId, order(item(100, 3, 5000), item(100, 1, 5001))).andExpectAll(
				status().isOk(),
				jsonPath("$.items.length()").value(2),
				jsonPath("$.items[0].orderItemId").value(hotId),
				jsonPath("$.items[0].quantity").value(3),
				jsonPath("$.items[1].options[0].optionName").value("ICE"),
				jsonPath("$.totalQuantity").value(4));

		assertThat(orderedQuantity()).isEqualTo(4);
		assertThat(count("order_item")).isEqualTo(2);
		assertConsistent();
	}

	// P4: 가격이 바뀐 뒤에도 기존 조합은 처음 주문한 가격을 유지하고, 새 조합만 현재 가격을 쓴다.
	@Test
	void keepsSnapshotOfExistingCombination() throws Exception {
		putOrder(leeId, order(item(100, 1, 5000, 5010))).andExpect(jsonPath("$.items[0].unitPrice").value(2000));
		jdbcTemplate.update("UPDATE menu SET name = '바뀐 이름', base_price = 1800 WHERE id = 100");
		jdbcTemplate.update("UPDATE menu_option SET name = '바뀐 샷', extra_price = 700 WHERE id = 5010");

		putOrder(leeId, order(item(100, 2, 5010, 5000), item(100, 1, 5001, 5010))).andExpectAll(
				jsonPath("$.items[0].menuName").value("아메리카노"),
				jsonPath("$.items[0].basePrice").value(1500),
				jsonPath("$.items[0].options[1].optionName").value("1샷"),
				jsonPath("$.items[0].options[1].extraPrice").value(500),
				jsonPath("$.items[0].unitPrice").value(2000),
				jsonPath("$.items[0].quantity").value(2),
				jsonPath("$.items[1].menuName").value("바뀐 이름"),
				jsonPath("$.items[1].basePrice").value(1800),
				jsonPath("$.items[1].unitPrice").value(3000),
				jsonPath("$.expectedAmount").value(7000));
	}

	// 한 잔 가격이 정확히 INT 최댓값이면 저장하고, 넘으면 500이 아니라 400으로 거부하며 기존 주문은 그대로다.
	@Test
	void rejectsUnitPriceBeyondStorageRange() throws Exception {
		CafeMenuFixture cafes = new CafeMenuFixture(jdbcTemplate);
		cafes.menu(104, 10, "비싼 메뉴", Integer.MAX_VALUE - 500, 4, true);
		cafes.group(1040, 104, "추가", 0, 1, 0);
		cafes.option(5040, 1040, "500원", 500, false, 0, true);
		cafes.option(5041, 1040, "501원", 501, false, 1, true);

		putOrder(leeId, order(item(104, 2, 5040))).andExpectAll(
				status().isOk(),
				jsonPath("$.items[0].unitPrice").value(Integer.MAX_VALUE),
				jsonPath("$.items[0].lineAmount").value(2L * Integer.MAX_VALUE),
				jsonPath("$.expectedAmount").value(2L * Integer.MAX_VALUE));
		Map<String, Object> before = itemRow();

		putOrder(leeId, order(item(104, 2, 5040), item(104, 1, 5041))).andExpectAll(error(400, "ORDER_PRICE_OUT_OF_RANGE"));
		putOrder(parkId, order(item(104, 1, 5041))).andExpectAll(error(400, "ORDER_PRICE_OUT_OF_RANGE"));

		assertThat(itemRow()).isEqualTo(before);
		assertThat(count("participation")).isEqualTo(1);
		assertThat(orderedQuantity()).isEqualTo(2);
		assertConsistent();
	}

	// 가격이 올라 현재 카탈로그로는 INT를 넘어도 기존 조합은 저장된 스냅샷을 쓰므로 수량을 늘릴 수 있다(P4).
	// 같은 가격으로 새 조합을 만들면 여전히 400이다.
	@Test
	void increasesExistingCombinationAfterCatalogPriceExceedsStorageRange() throws Exception {
		CafeMenuFixture cafes = new CafeMenuFixture(jdbcTemplate);
		cafes.menu(104, 10, "비싼 메뉴", Integer.MAX_VALUE - 500, 4, true);
		cafes.group(1040, 104, "추가", 0, 1, 0);
		cafes.option(5040, 1040, "500원", 500, false, 0, true);
		putOrder(leeId, order(item(104, 1, 5040))).andExpect(status().isOk());
		jdbcTemplate.update("UPDATE menu_option SET extra_price = 501 WHERE id = 5040");

		putOrder(leeId, order(item(104, 2, 5040))).andExpectAll(
				status().isOk(),
				jsonPath("$.items[0].unitPrice").value(Integer.MAX_VALUE),
				jsonPath("$.items[0].options[0].extraPrice").value(500),
				jsonPath("$.items[0].quantity").value(2),
				jsonPath("$.expectedAmount").value(2L * Integer.MAX_VALUE));
		putOrder(parkId, order(item(104, 1, 5040))).andExpectAll(error(400, "ORDER_PRICE_OUT_OF_RANGE"));

		assertThat(count("participation")).isEqualTo(1);
		assertThat(orderedQuantity()).isEqualTo(2);
		assertConsistent();
	}

	// 기존 조합의 수량을 늘릴 때도 메뉴·옵션 유효성은 다시 검사한다.
	@Test
	void revalidatesExistingCombinationOnIncreaseEvenWithStoredSnapshot() throws Exception {
		putOrder(leeId, order(item(100, 1, 5000))).andExpect(status().isOk());
		jdbcTemplate.update("UPDATE menu_option SET is_active = FALSE WHERE id = 5000");

		putOrder(leeId, order(item(100, 2, 5000))).andExpectAll(error(400, "INVALID_MENU_OPTION"));

		assertThat(orderedQuantity()).isEqualTo(1);
		assertConsistent();
	}

	// 한 줄이라도 거부되면 기존 주문은 그대로다.
	@Test
	void keepsPreviousOrderWhenAnyLineFails() throws Exception {
		putOrder(leeId, order(item(100, 1, 5000))).andExpect(status().isOk());
		Map<String, Object> before = itemRow();

		putOrder(leeId, order(item(100, 2, 5000), item(200, 1))).andExpectAll(error(400, "INVALID_MENU"));

		assertThat(itemRow()).isEqualTo(before);
		assertThat(count("order_item")).isEqualTo(1);
		assertThat(orderedQuantity()).isEqualTo(1);
	}

	// 정원에 도달하면 총수량 증가만 막고 같은 총수량의 변경과 감소는 허용한다(권한표 10장).
	@Test
	void appliesCapacity() throws Exception {
		putOrder(leeId, order(item(100, 4, 5000))).andExpect(status().isOk());
		putOrder(parkId, order(item(101, 3))).andExpectAll(error(409, "ORDER_QUANTITY_EXCEEDED"));
		assertThat(count("participation")).isEqualTo(1);
		putOrder(parkId, order(item(101, 2))).andExpect(status().isOk());

		putOrder(leeId, order(item(100, 4, 5001))).andExpect(status().isOk());
		putOrder(leeId, order(item(100, 4, 5001), item(101, 1))).andExpectAll(error(409, "ORDER_QUANTITY_EXCEEDED"));
		putOrder(leeId, order(item(100, 3, 5001))).andExpect(status().isOk());

		assertThat(orderedQuantity()).isEqualTo(5);
		assertConsistent();
	}

	@Test
	void rejectsChangesAfterDeadline() throws Exception {
		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());
		CLOCK.set(DEADLINE.toInstant());

		putOrder(leeId, order(item(101, 2))).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
		putOrder(parkId, order(item(101, 1))).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
		withdraw(leeId).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));

		assertThat(orderedQuantity()).isEqualTo(1);
		assertConsistent();
	}

	@Test
	void rejectsChangesAfterCancel() throws Exception {
		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());
		mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/cancel").with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"사유\"}")).andExpect(status().isOk());

		putOrder(leeId, order(item(101, 2))).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
		withdraw(leeId).andExpectAll(error(409, "RECRUITMENT_NOT_OPEN"));
		// 취소해도 참여 행은 남는다.
		assertThat(count("participation")).isEqualTo(1);
	}

	// CAT-06, P5, P10: 판매 중단 카페는 감소와 철회만 허용한다. 새 조합은 신규 주문이다.
	@Test
	void allowsOnlyDecreaseInInactiveCafe() throws Exception {
		putOrder(leeId, order(item(100, 2, 5000))).andExpect(status().isOk());
		fixture.setCafeActive(OrderTestData.CAFE, false);

		putOrder(parkId, order(item(101, 1))).andExpectAll(error(409, "CAFE_NOT_ORDERABLE"));
		putOrder(leeId, order(item(100, 3, 5000))).andExpectAll(error(409, "CAFE_NOT_ORDERABLE"));
		putOrder(leeId, order(item(100, 1, 5001))).andExpectAll(error(409, "CAFE_NOT_ORDERABLE"));
		putOrder(leeId, order(item(100, 1, 5000))).andExpectAll(status().isOk(), jsonPath("$.totalQuantity").value(1));
		withdraw(leeId).andExpect(status().isNoContent());

		assertThat(orderedQuantity()).isZero();
		assertNoParticipation();
	}

	@Test
	void allowsDecreaseOfMenuStoppedAfterOrder() throws Exception {
		putOrder(leeId, order(item(101, 2))).andExpect(status().isOk());
		jdbcTemplate.update("UPDATE menu SET is_active = FALSE WHERE id = 101");

		putOrder(leeId, order(item(101, 3))).andExpectAll(error(400, "INVALID_MENU"));
		putOrder(leeId, order(item(101, 1))).andExpectAll(status().isOk(), jsonPath("$.items[0].unitPrice").value(3000));
	}

	// P3: 철회는 행을 지우고 정원을 돌려준다. 모집 중이면 다시 참여할 수 있다.
	@Test
	void withdrawsAndRejoins() throws Exception {
		putOrder(leeId, order(item(100, 2, 5000, 5010), item(101, 1))).andExpect(status().isOk());

		withdraw(leeId).andExpect(status().isNoContent());

		assertNoParticipation();
		withdraw(leeId).andExpectAll(error(404, "PARTICIPATION_NOT_FOUND"));
		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());
		assertThat(orderedQuantity()).isEqualTo(1);
		assertConsistent();
	}

	@Test
	void requiresLoginAndExistingRecruitment() throws Exception {
		mockMvc.perform(put(path(recruitmentId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(order(item(101, 1)))).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(put(path(recruitmentId)).with(as(leeId)).contentType(MediaType.APPLICATION_JSON)
				.content(order(item(101, 1)))).andExpectAll(error(403, "INVALID_CSRF_TOKEN"));
		mockMvc.perform(delete(path(recruitmentId)).with(csrf())).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(put(path(999999)).with(as(leeId)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(order(item(101, 1)))).andExpectAll(error(404, "RECRUITMENT_NOT_FOUND"));

		assertNoParticipation();
	}

	@Test
	void showsParticipantRoleAndCancelReason() throws Exception {
		putOrder(kimId, order(item(101, 1))).andExpect(status().isOk());
		putOrder(leeId, order(item(101, 1))).andExpect(status().isOk());
		mockMvc.perform(post("/api/recruitments/" + recruitmentId + "/cancel").with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"카페 휴무\"}")).andExpect(status().isOk());

		detail(kimId).andExpectAll(jsonPath("$.viewerRole").value("HOST"), jsonPath("$.cancelReason").value("카페 휴무"));
		detail(leeId).andExpectAll(jsonPath("$.viewerRole").value("PARTICIPANT"),
				jsonPath("$.cancelReason").value("카페 휴무"));
		detail(parkId).andExpectAll(jsonPath("$.viewerRole").value("MEMBER"), jsonPath("$.cancelReason").value(nullValue()));
	}

	// BP-06: 담당자 본인 주문만 있으면 다른 참여자가 없는 것으로 본다. 카페는 주문이 하나라도 있으면 바꿀 수 없다(M7).
	@Test
	void restrictsRecruitmentUpdateByParticipants() throws Exception {
		putOrder(kimId, order(item(101, 1))).andExpect(status().isOk());
		updateRecruitment("새 장소", DEADLINE.minusMinutes(5), 1L, 6).andExpect(status().isOk());
		updateRecruitment("새 장소", DEADLINE, 2L, 6).andExpectAll(error(409, "CAFE_CANNOT_BE_CHANGED"));

		putOrder(leeId, order(item(101, 2))).andExpect(status().isOk());

		updateRecruitment("다른 장소", DEADLINE.minusMinutes(5), 1L, 6)
				.andExpectAll(error(409, "RECRUITMENT_HAS_PARTICIPANTS"));
		updateRecruitment("새 장소", DEADLINE.minusMinutes(10), 1L, 6)
				.andExpectAll(error(409, "DEADLINE_CANNOT_BE_SHORTENED"));
		updateRecruitment("새 장소", DEADLINE.minusMinutes(5), 1L, 2)
				.andExpectAll(error(409, "MAX_QUANTITY_BELOW_ORDERED"));
		updateRecruitment("새 장소", DEADLINE.plusMinutes(10), 1L, 3).andExpectAll(status().isOk(),
				jsonPath("$.maxQuantity").value(3), jsonPath("$.remainingQuantity").value(0));
	}

	private ResultActions putOrder(long memberId, String body) throws Exception {
		return mockMvc.perform(put(path(recruitmentId)).with(as(memberId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private ResultActions withdraw(long memberId) throws Exception {
		return mockMvc.perform(delete(path(recruitmentId)).with(as(memberId)).with(csrf()));
	}

	private ResultActions detail(long memberId) throws Exception {
		return mockMvc.perform(get("/api/recruitments/" + recruitmentId).with(as(memberId)));
	}

	private ResultActions updateRecruitment(String place, OffsetDateTime deadline, long cafeId, int max)
			throws Exception {
		String body = "{\"title\":\"제목\",\"cafeId\":%d,\"pickupPlace\":\"%s\",\"deadlineAt\":\"%s\",\"expectedReturnAt\":\"%s\",\"maxQuantity\":%d}"
				.formatted(cafeId, place, deadline, deadline.plusMinutes(30), max);
		return mockMvc.perform(put("/api/recruitments/" + recruitmentId).with(as(kimId)).with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static long itemId(ResultActions result, int index) throws Exception {
		String body = result.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		return ((Number) JsonPath.read(body, "$.items[" + index + "].orderItemId")).longValue();
	}

	private static String path(long recruitmentId) {
		return "/api/recruitments/" + recruitmentId + "/participations/me";
	}

	private static RecruitmentRequest request(String place, OffsetDateTime deadline, long cafeId, int max) {
		return new RecruitmentRequest("제목", cafeId, place, deadline, deadline.plusMinutes(30), max);
	}

	private static RequestPostProcessor as(long memberId) {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(memberId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	private Map<String, Object> itemRow() {
		return jdbcTemplate.queryForMap("SELECT id, quantity, unit_price, updated_at FROM order_item");
	}

	private int orderedQuantity() {
		return jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitmentId);
	}

	private int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	private void assertNoParticipation() {
		assertThat(count("participation")).isZero();
		assertThat(count("order_item")).isZero();
		assertThat(count("order_item_option")).isZero();
		assertThat(orderedQuantity()).isZero();
	}

	/** I3: 모집의 주문 수량은 품목 수량의 합과 같다. */
	private void assertConsistent() {
		Integer sum = jdbcTemplate.queryForObject("SELECT COALESCE(SUM(i.quantity), 0) FROM order_item i "
				+ "JOIN participation p ON p.id = i.participation_id WHERE p.recruitment_id = ?", Integer.class,
				recruitmentId);
		assertThat(orderedQuantity()).isEqualTo(sum);
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
