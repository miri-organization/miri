package com.miri.backend.cafe;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.RealCafeMenuExpectation.Combination;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 추가 옵션 변경분(0002)을 적용해도 그 전에 저장한 주문 품목의 스냅샷(메뉴명·옵션명·단가·수량·금액)이 DB와 API 모두에서
 * 그대로인지, 0002로 추가된 옵션은 새 주문에서 서버가 계산하고 스냅샷으로 남기는지 하나의 격리 MySQL에서 순서대로
 * 확인한다. 제품 코드는 바꾸지 않는다.
 *
 * <p>기대 가격은 원본 시트({@link RealCafeMenuExpectation})에서, 추가 옵션 금액은 승인 근거(스타벅스 샷·시럽 추가 800원)에서
 * 따로 적는다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RealCafeMenuCustomOptionSnapshotTests {

	private static final String STARBUCKS = "스타벅스 가천대학교점";

	private static final String AMERICANO_HOT = "카페 아메리카노 (HOT)";

	private static final String LATTE_ICE = "카페 라떼 (ICE)";

	/** 승인 근거: 스타벅스 샷 추가·시럽 추가는 각각 800원. */
	private static final int STARBUCKS_EXTRA = 800;

	private static final int ADDED_GROUPS = 63;

	private static final int ADDED_OPTIONS = 108;

	private static final String ORDER_ITEMS = """
			SELECT id, participation_id, menu_id, menu_name, base_price, unit_price, quantity, created_at, updated_at
			FROM order_item WHERE participation_id = ? ORDER BY id""";

	private static final String ORDER_ITEM_OPTIONS = """
			SELECT o.order_item_id, o.menu_option_id, o.group_name, o.option_name, o.extra_price
			FROM order_item_option o JOIN order_item i ON i.id = o.order_item_id
			WHERE i.participation_id = ? ORDER BY o.order_item_id, o.menu_option_id""";

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MySQLContainer mysql;

	@Autowired
	private RecruitmentService recruitmentService;

	private MockMvc mockMvc;

	private RecruitmentFixture fixture;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		fixture.deleteAll();
	}

	@AfterEach
	void cleanUp() {
		// 주문과 카탈로그(0002 행 포함)를 모두 지워 같은 컨테이너를 쓰는 다른 테스트에 영향을 주지 않는다.
		fixture.deleteAll();
	}

	@Test
	void keepsExistingOrderSnapshotAcrossCustomOptionChangeAndSnapshotsNewOptions() throws Exception {
		RealCafeMenuExpectation expected = RealCafeMenuExpectation.load();

		// Step 1. 빈 카탈로그에 0001을 적용한다.
		assertThat(catalogCounts()).containsExactly(0, 0, 0, 0, 0);
		assertSucceeded(RealCafeMenuData.run(mysql, RealCafeMenuData.INITIAL_LOAD));
		assertThat(catalogCounts()).containsExactly(RealCafeMenuExpectation.CAFE_COUNT,
				RealCafeMenuExpectation.CATEGORY_COUNT, RealCafeMenuExpectation.MENU_COUNT,
				RealCafeMenuExpectation.GROUP_COUNT, RealCafeMenuExpectation.OPTION_COUNT);
		long americano = menuId(AMERICANO_HOT);
		long latte = menuId(LATTE_ICE);
		mockMvc.perform(get("/api/menus/{id}", americano)).andExpectAll(status().isOk(),
				jsonPath("$.optionGroups[*].name").value(contains("온도", "사이즈")));

		// Step 2. 0002 적용 전 카탈로그로 실제 주문을 만든다(주문 API, 옵션 ID는 메뉴 상세 응답에서 고른다).
		long hostId = fixture.member("host@example.com", "host");
		long guestId = fixture.member("guest@example.com", "guest");
		long recruitmentId = recruitment(hostId);
		int americanoTall = expected.prices.get(new Combination(STARBUCKS, category(AMERICANO_HOT), AMERICANO_HOT, "HOT", "Tall"));
		int latteGrande = expected.prices.get(new Combination(STARBUCKS, category(LATTE_ICE), LATTE_ICE, "ICE", "Grande"));
		long hot = apiOption(americano, "HOT");
		long tall = apiOption(americano, "Tall");
		long ice = apiOption(latte, "ICE");
		long grande = apiOption(latte, "Grande");
		String savedBody = putOrder(recruitmentId, guestId,
				order(item(americano, 2, tall, hot), item(latte, 1, grande, ice)))
				.andExpectAll(status().isOk(),
						jsonPath("$.items[0].menuName").value(AMERICANO_HOT),
						jsonPath("$.items[0].options[*].optionName").value(contains("HOT", "Tall")),
						jsonPath("$.items[0].unitPrice").value(americanoTall),
						jsonPath("$.items[0].quantity").value(2),
						jsonPath("$.items[0].lineAmount").value(2L * americanoTall),
						jsonPath("$.items[1].menuName").value(LATTE_ICE),
						jsonPath("$.items[1].options[*].optionName").value(contains("ICE", "Grande")),
						jsonPath("$.items[1].unitPrice").value(latteGrande),
						jsonPath("$.items[1].quantity").value(1),
						jsonPath("$.items[1].lineAmount").value((long) latteGrande),
						jsonPath("$.totalQuantity").value(3),
						jsonPath("$.expectedAmount").value(2L * americanoTall + latteGrande))
				.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		long participationId = participationId(recruitmentId, guestId);
		List<Map<String, Object>> itemsBefore = jdbcTemplate.queryForList(ORDER_ITEMS, participationId);
		List<Map<String, Object>> optionsBefore = jdbcTemplate.queryForList(ORDER_ITEM_OPTIONS, participationId);
		Map<String, Object> participationBefore = participationRow(participationId);
		String myOrderBefore = myOrder(recruitmentId, guestId);
		// DB에 저장된 스냅샷 값 자체를 원본 기대값과 대조한다.
		assertThat(itemsBefore).extracting(row -> row.get("menu_name") + "|" + row.get("unit_price") + "|"
				+ row.get("quantity")).containsExactly(AMERICANO_HOT + "|" + americanoTall + "|2",
						LATTE_ICE + "|" + latteGrande + "|1");
		assertThat(optionsBefore).extracting(row -> row.get("group_name") + ":" + row.get("option_name") + ":"
				+ row.get("extra_price")).containsExactlyInAnyOrder("온도:HOT:0", "사이즈:Tall:800", "온도:ICE:0",
						"사이즈:Grande:600");
		assertThat(totalAmount(participationId)).isEqualTo(2L * americanoTall + latteGrande);

		// Step 3. 0002를 적용한다. 선택 그룹 63개, 옵션 108개가 늘고 주문한 메뉴에도 새 그룹이 붙는다.
		assertSucceeded(RealCafeMenuData.run(mysql, RealCafeMenuData.CUSTOM_OPTIONS));
		assertThat(catalogCounts()).containsExactly(RealCafeMenuExpectation.CAFE_COUNT,
				RealCafeMenuExpectation.CATEGORY_COUNT, RealCafeMenuExpectation.MENU_COUNT,
				RealCafeMenuExpectation.GROUP_COUNT + ADDED_GROUPS, RealCafeMenuExpectation.OPTION_COUNT + ADDED_OPTIONS);
		mockMvc.perform(get("/api/menus/{id}", americano)).andExpectAll(status().isOk(),
				jsonPath("$.optionGroups[*].name").value(contains("온도", "사이즈", "샷 추가", "시럽 추가")));

		// Step 4. 기존 주문을 다시 조회한다. DB의 스냅샷 행과 조회 API 응답이 적용 전과 완전히 같다.
		assertThat(jdbcTemplate.queryForList(ORDER_ITEMS, participationId)).isEqualTo(itemsBefore);
		assertThat(jdbcTemplate.queryForList(ORDER_ITEM_OPTIONS, participationId)).isEqualTo(optionsBefore);
		assertThat(participationRow(participationId)).isEqualTo(participationBefore);
		assertThat(totalAmount(participationId)).isEqualTo(2L * americanoTall + latteGrande);
		assertThat(myOrder(recruitmentId, guestId)).isEqualTo(myOrderBefore);
		assertThat(JsonPath.<List<Object>>read(myOrderBefore, "$.items")).isEqualTo(JsonPath.read(savedBody, "$.items"));

		// Step 5. 0002로 추가된 옵션으로 새 주문을 만든다. 서버가 추가 금액을 더하고 새 옵션명을 스냅샷으로 남긴다.
		long shot = apiOption(americano, "샷 추가");
		long syrup = apiOption(americano, "시럽 추가");
		int customUnitPrice = americanoTall + STARBUCKS_EXTRA + STARBUCKS_EXTRA;
		putOrder(recruitmentId, hostId, order(item(americano, 1, syrup, shot, tall, hot)))
				.andExpectAll(status().isOk(),
						jsonPath("$.items[0].menuName").value(AMERICANO_HOT),
						jsonPath("$.items[0].options[*].optionName").value(contains("HOT", "Tall", "샷 추가", "시럽 추가")),
						jsonPath("$.items[0].unitPrice").value(customUnitPrice),
						jsonPath("$.expectedAmount").value((long) customUnitPrice));
		long hostParticipationId = participationId(recruitmentId, hostId);
		assertThat(jdbcTemplate.queryForList(ORDER_ITEMS, hostParticipationId)).singleElement()
				.satisfies(row -> {
					assertThat(row.get("menu_name")).isEqualTo(AMERICANO_HOT);
					assertThat(row.get("unit_price")).isEqualTo(customUnitPrice);
					assertThat(row.get("quantity")).isEqualTo(1);
				});
		assertThat(jdbcTemplate.queryForList(ORDER_ITEM_OPTIONS, hostParticipationId))
				.extracting(row -> row.get("group_name") + ":" + row.get("option_name") + ":" + row.get("extra_price"))
				.containsExactlyInAnyOrder("온도:HOT:0", "사이즈:Tall:800", "샷 추가:샷 추가:" + STARBUCKS_EXTRA,
						"시럽 추가:시럽 추가:" + STARBUCKS_EXTRA);

		// 새 주문은 기존 주문에 영향을 주지 않고, 취합에서는 옵션 조합별로 나뉜다.
		assertThat(jdbcTemplate.queryForList(ORDER_ITEMS, participationId)).isEqualTo(itemsBefore);
		assertThat(jdbcTemplate.queryForList(ORDER_ITEM_OPTIONS, participationId)).isEqualTo(optionsBefore);
		assertThat(myOrder(recruitmentId, guestId)).isEqualTo(myOrderBefore);
		String orders = mockMvc.perform(get("/api/recruitments/{id}/orders", recruitmentId).with(as(hostId)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
		List<Map<String, Object>> totals = JsonPath.read(orders, "$.menuTotals[?(@.menuName == '" + AMERICANO_HOT + "')]");
		assertThat(totals).extracting(total -> String.join(", ",
				JsonPath.<List<String>>read(total, "$.options[*].optionName")) + " x" + total.get("totalQuantity"))
				.containsExactlyInAnyOrder("HOT, Tall x2", "HOT, Tall, 샷 추가, 시럽 추가 x1");
	}

	private List<Integer> catalogCounts() {
		return List.of("cafe", "menu_category", "menu", "menu_option_group", "menu_option").stream()
				.map(table -> jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class)).toList();
	}

	private long menuId(String name) {
		return jdbcTemplate.queryForObject("""
				SELECT m.id FROM menu m JOIN menu_category c ON c.id = m.category_id JOIN cafe f ON f.id = c.cafe_id
				WHERE f.name = ? AND m.name = ?""", Long.class, STARBUCKS, name);
	}

	private String category(String menuName) {
		return jdbcTemplate.queryForObject("""
				SELECT c.name FROM menu m JOIN menu_category c ON c.id = m.category_id JOIN cafe f ON f.id = c.cafe_id
				WHERE f.name = ? AND m.name = ?""", String.class, STARBUCKS, menuName);
	}

	private long recruitment(long hostId) {
		long cafeId = jdbcTemplate.queryForObject("SELECT id FROM cafe WHERE name = ?", Long.class, STARBUCKS);
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30)
				.truncatedTo(ChronoUnit.SECONDS);
		return recruitmentService.create(hostId,
				new RecruitmentRequest("커피 사러 가요", cafeId, "AI공학관", deadline, deadline.plusMinutes(30), 20))
				.recruitmentId();
	}

	private long participationId(long recruitmentId, long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private Map<String, Object> participationRow(long participationId) {
		return jdbcTemplate.queryForMap("SELECT * FROM participation WHERE id = ?", participationId);
	}

	/** 저장된 스냅샷만으로 계산한 총 주문 금액. */
	private long totalAmount(long participationId) {
		return jdbcTemplate.queryForObject(
				"SELECT SUM(CAST(unit_price AS SIGNED) * quantity) FROM order_item WHERE participation_id = ?",
				Long.class, participationId);
	}

	private String myOrder(long recruitmentId, long memberId) throws Exception {
		return mockMvc.perform(get("/api/recruitments/{id}/participations/me", recruitmentId).with(as(memberId)))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
	}

	private long apiOption(long menuId, String name) throws Exception {
		String body = mockMvc.perform(get("/api/menus/{id}", menuId)).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		List<Number> ids = JsonPath.read(body, "$.optionGroups[*].options[?(@.name == '" + name + "')].optionId");
		assertThat(ids).as(name).hasSize(1);
		return ids.getFirst().longValue();
	}

	private ResultActions putOrder(long recruitmentId, long memberId, String body) throws Exception {
		return mockMvc.perform(put("/api/recruitments/{id}/participations/me", recruitmentId).with(as(memberId))
				.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static RequestPostProcessor as(long memberId) {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(memberId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	private static void assertSucceeded(ExecResult result) {
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();
	}

}
