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
import java.nio.file.Files;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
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
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.mysql.MySQLContainer;

import com.jayway.jsonpath.JsonPath;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.cafe.RealCafeMenuCatalog.Group;
import com.miri.backend.cafe.RealCafeMenuCatalog.Menu;
import com.miri.backend.cafe.RealCafeMenuCatalog.Option;
import com.miri.backend.cafe.RealCafeMenuExpectation.Combination;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 실데이터를 적재한 DB에서 카탈로그 조회 API와 주문 API가 그대로 동작하는지 확인한다. 제품 코드는 바꾸지 않았다.
 * 가격 기대값은 원본 시트({@link RealCafeMenuExpectation})에서 가져온다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class RealCafeMenuOrderTests {

	private static final String STARBUCKS = "스타벅스 가천대학교점";

	private static RealCafeMenuExpectation expected;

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

	private Map<String, Menu> starbucks;

	private long hostId;

	private long participantId;

	@BeforeAll
	static void loadExpectation() throws Exception {
		expected = RealCafeMenuExpectation.load();
	}

	@BeforeEach
	void setUp() throws Exception {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		fixture = new RecruitmentFixture(jdbcTemplate);
		fixture.deleteAll();
		ExecResult load = RealCafeMenuData.run(mysql, RealCafeMenuData.INITIAL_LOAD);
		assertThat(load.getExitCode()).as(load.getStderr()).isZero();
		starbucks = menusOf(STARBUCKS);
		hostId = fixture.member("host@example.com", "host");
		participantId = fixture.member("guest@example.com", "guest");
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void catalogApisServeAllLoadedMenus() throws Exception {
		String cafes = mockMvc.perform(get("/api/cafes")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString(StandardCharsets.UTF_8);
		List<Map<String, Object>> items = JsonPath.read(cafes, "$.items");
		assertThat(items).extracting(cafe -> cafe.get("name") + " | " + cafe.get("address"))
				.containsExactlyInAnyOrderElementsOf(RealCafeMenuExpectation.CAFES.values().stream()
						.map(cafe -> cafe.name() + " | " + cafe.address()).toList());

		int categories = 0;
		for (Map<String, Object> cafe : items) {
			String body = mockMvc.perform(get("/api/cafes/{id}/menus", cafe.get("cafeId"))).andExpect(status().isOk())
					.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
			List<Object> menus = JsonPath.read(body, "$.categories[*].menus[*]");
			assertThat(menus).as((String) cafe.get("name"))
					.hasSize(expected.menusPerCafe.get((String) cafe.get("name")));
			categories += JsonPath.<List<Object>>read(body, "$.categories").size();
			assertThat(body).doesNotContain(RealCafeMenuExpectation.EXCLUDED_MENU_NAME);
		}
		assertThat(categories).isEqualTo(RealCafeMenuExpectation.CATEGORY_COUNT);

		// 모든 메뉴의 상세가 열리고, 응답의 옵션은 등록한 온도·사이즈뿐이다(미확정 추가 옵션 없음).
		List<Menu> all = RealCafeMenuCatalog.menus(jdbcTemplate);
		assertThat(all).hasSize(RealCafeMenuExpectation.MENU_COUNT);
		for (Menu menu : all) {
			String body = mockMvc.perform(get("/api/menus/{id}", menu.id())).andExpect(status().isOk()).andReturn()
					.getResponse().getContentAsString(StandardCharsets.UTF_8);
			assertThat(JsonPath.<List<String>>read(body, "$.optionGroups[*].name")).as(menu.name())
					.isSubsetOf(RealCafeMenuExpectation.TEMPERATURE_GROUP, RealCafeMenuExpectation.SIZE_GROUP)
					.hasSize(menu.groups().size());
			assertThat(JsonPath.<List<Object>>read(body, "$.optionGroups[*].options[*]"))
					.hasSize(menu.groups().stream().mapToInt(group -> group.options().size()).sum());
		}

		mockMvc.perform(get("/api/menus/{id}", starbucks.get("카페 아메리카노 (ICE)").id())).andExpectAll(
				status().isOk(),
				jsonPath("$.basePrice").value(price("카페 아메리카노 (ICE)", "ICE", "Tall")),
				jsonPath("$.optionGroups[0].name").value("온도"),
				jsonPath("$.optionGroups[0].options[*].name").value(contains("ICE")),
				jsonPath("$.optionGroups[1].name").value("사이즈"),
				jsonPath("$.optionGroups[1].options[*].name").value(contains("Tall", "Grande", "Venti")),
				jsonPath("$.optionGroups[1].options[0].isDefault").value(true));
	}

	@Test
	void ordersRealMenusWithServerCalculatedPrices() throws Exception {
		long recruitmentId = recruitment(STARBUCKS);
		Menu hot = starbucks.get("카페 아메리카노 (HOT)");
		Menu ice = starbucks.get("카페 아메리카노 (ICE)");
		Menu bottle = starbucks.values().stream().filter(menu -> menu.groups().isEmpty()).findFirst().orElseThrow();
		int hotTall = price("카페 아메리카노 (HOT)", "HOT", "Tall");
		int iceVenti = price("카페 아메리카노 (ICE)", "ICE", "Venti");
		int bottlePrice = expected.prices.get(new Combination(STARBUCKS, bottle.category(), bottle.name(), null, null));

		// 화면처럼 카탈로그 상세 응답에서 옵션 ID를 골라 주문한다. 병음료는 빈 옵션 배열이다.
		putOrder(recruitmentId, order(item(hot.id(), 2, apiOption(hot.id(), "HOT"), apiOption(hot.id(), "Tall")),
				item(ice.id(), 1, apiOption(ice.id(), "ICE"), apiOption(ice.id(), "Venti")), item(bottle.id(), 1)))
				.andExpectAll(
						status().isOk(),
						jsonPath("$.items[0].menuName").value("카페 아메리카노 (HOT)"),
						jsonPath("$.items[0].unitPrice").value(hotTall),
						jsonPath("$.items[1].menuName").value("카페 아메리카노 (ICE)"),
						jsonPath("$.items[1].unitPrice").value(iceVenti),
						jsonPath("$.items[2].unitPrice").value(bottlePrice),
						jsonPath("$.totalQuantity").value(4),
						jsonPath("$.expectedAmount").value(2L * hotTall + iceVenti + bottlePrice));

		// 다른 두 지점도 실제 ID로 기본 선택 조합을 주문할 수 있다.
		for (String cafe : List.of("빽다방 성남가천대역점", "메가MGC커피 가천대역점")) {
			Menu menu = menusOf(cafe).values().stream().filter(m -> !m.groups().isEmpty()).findFirst().orElseThrow();
			long[] defaults = menu.groups().stream()
					.mapToLong(group -> group.options().stream().filter(Option::isDefault).findFirst().orElseThrow().id())
					.toArray();
			putOrder(recruitment(cafe), order(item(menu.id(), 1, defaults))).andExpectAll(status().isOk(),
					jsonPath("$.items[0].unitPrice").value(menu.basePrice()));
		}
	}

	@Test
	void rejectsIceShortAndOptionsOfOtherMenus() throws Exception {
		long recruitmentId = recruitment(STARBUCKS);
		Menu hot = starbucks.get("카페 아메리카노 (HOT)");
		Menu ice = starbucks.get("카페 아메리카노 (ICE)");
		assertThat(ice.groups()).flatExtracting(Group::options).extracting(Option::name).doesNotContain("Short");

		// ICE 메뉴에 HOT 메뉴의 Short를 붙이면 다른 메뉴의 옵션이다.
		putOrder(recruitmentId, order(item(ice.id(), 1, option(ice, "ICE"), option(hot, "Short"))))
				.andExpectAll(error(400, "INVALID_MENU_OPTION"));
		putOrder(recruitmentId, order(item(hot.id(), 1, option(hot, "HOT"), option(ice, "Tall"))))
				.andExpectAll(error(400, "INVALID_MENU_OPTION"));
		// 필수 사이즈를 고르지 않으면 선택 개수 위반이다.
		putOrder(recruitmentId, order(item(ice.id(), 1, option(ice, "ICE"))))
				.andExpectAll(error(400, "INVALID_OPTION_SELECTION"));
		// 다른 지점의 메뉴
		Menu other = menusOf("메가MGC커피 가천대역점").values().iterator().next();
		putOrder(recruitmentId, order(item(other.id(), 1))).andExpectAll(error(400, "INVALID_MENU"));

		// 판매 중단한 옵션
		jdbcTemplate.update("UPDATE menu_option SET is_active = FALSE WHERE id = ?", option(ice, "Venti"));
		putOrder(recruitmentId, order(item(ice.id(), 1, option(ice, "ICE"), option(ice, "Venti"))))
				.andExpectAll(error(400, "INVALID_MENU_OPTION"));

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM participation", Integer.class)).isZero();
	}

	// 변경분 SQL로 가격을 바꿔도 이미 등록한 주문 품목의 이름과 가격(스냅샷)은 그대로다.
	@Test
	void keepsOrderSnapshotAfterPriceChange() throws Exception {
		long recruitmentId = recruitment(STARBUCKS);
		Menu hot = starbucks.get("카페 아메리카노 (HOT)");
		int hotTall = price("카페 아메리카노 (HOT)", "HOT", "Tall");
		putOrder(recruitmentId, order(item(hot.id(), 1, option(hot, "HOT"), option(hot, "Tall"))))
				.andExpect(status().isOk());

		String change = Files.readString(RealCafeMenuData.DIR.resolve("changes/TEMPLATE-price-change.sql.example"),
				StandardCharsets.UTF_8)
				.replace("{menu_id}", Long.toString(hot.id()))
				.replace("{old_price}", Integer.toString(hot.basePrice()))
				.replace("{new_price}", Integer.toString(hot.basePrice() + 300));
		ExecResult result = RealCafeMenuData.run(mysql, "0002-test.sql", change);
		assertThat(result.getExitCode()).as(result.getStderr()).isZero();

		mockMvc.perform(get("/api/menus/{id}", hot.id())).andExpect(jsonPath("$.basePrice").value(hot.basePrice() + 300));
		mockMvc.perform(get("/api/recruitments/{id}/participations/me", recruitmentId).with(as(participantId)))
				.andExpectAll(
						status().isOk(),
						jsonPath("$.items[0].menuName").value("카페 아메리카노 (HOT)"),
						jsonPath("$.items[0].basePrice").value(hot.basePrice()),
						jsonPath("$.items[0].unitPrice").value(hotTall),
						jsonPath("$.expectedAmount").value(hotTall));
	}

	private long recruitment(String cafe) {
		long cafeId = jdbcTemplate.queryForObject("SELECT id FROM cafe WHERE name = ?", Long.class, cafe);
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.ofHours(9)).plusMinutes(30)
				.truncatedTo(ChronoUnit.SECONDS);
		return recruitmentService.create(hostId,
				new RecruitmentRequest("커피 사러 가요", cafeId, "AI공학관", deadline, deadline.plusMinutes(30), 20))
				.recruitmentId();
	}

	private int price(String menu, String temperature, String size) {
		Menu found = starbucks.get(menu);
		return expected.prices.get(new Combination(STARBUCKS, found.category(), menu, temperature, size));
	}

	private Map<String, Menu> menusOf(String cafe) {
		return RealCafeMenuCatalog.menus(jdbcTemplate).stream().filter(menu -> menu.cafe().equals(cafe))
				.collect(Collectors.toMap(Menu::name, Function.identity()));
	}

	private long apiOption(long menuId, String name) throws Exception {
		String body = mockMvc.perform(get("/api/menus/{id}", menuId)).andExpect(status().isOk()).andReturn()
				.getResponse().getContentAsString(StandardCharsets.UTF_8);
		List<Number> ids = JsonPath.read(body, "$.optionGroups[*].options[?(@.name == '" + name + "')].optionId");
		assertThat(ids).as(name).hasSize(1);
		return ids.getFirst().longValue();
	}

	private static long option(Menu menu, String name) {
		return menu.groups().stream().flatMap(group -> group.options().stream())
				.filter(option -> option.name().equals(name)).findFirst().orElseThrow().id();
	}

	private ResultActions putOrder(long recruitmentId, String body) throws Exception {
		return mockMvc.perform(put("/api/recruitments/{id}/participations/me", recruitmentId).with(as(participantId))
				.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private static RequestPostProcessor as(long memberId) {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(memberId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] { status().is(status), jsonPath("$.code").value(code) };
	}

}
