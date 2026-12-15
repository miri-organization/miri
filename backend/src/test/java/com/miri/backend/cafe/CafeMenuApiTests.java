package com.miri.backend.cafe;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;

import jakarta.persistence.EntityManagerFactory;

@SpringBootTest(properties = { "spring.jpa.properties.hibernate.generate_statistics=true",
		"miri.receipt.cleanup-enabled=false" })
@Import(TestcontainersConfiguration.class)
class CafeMenuApiTests {

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private MockMvc mockMvc;

	private CafeMenuFixture fixture;

	private Statistics statistics;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		fixture = new CafeMenuFixture(jdbcTemplate);

		// 표시 순서와 ID 순서를 일부러 다르게 둔다.
		fixture.cafe(1, "가천커피", "성남시 가상로 1", 2, true);
		fixture.cafe(2, "공학관다방", null, 1, true);
		fixture.cafe(3, "휴업카페", null, 0, false);

		fixture.category(10, 1, "논커피", 2, true);
		fixture.category(11, 1, "커피", 1, true);
		fixture.category(12, 1, "판매중단 카테고리", 0, false);
		fixture.category(13, 1, "빈 카테고리", 3, true);
		fixture.category(30, 3, "커피", 0, true);

		fixture.menu(100, 11, "카페라떼", 2900, 2, true);
		fixture.menu(101, 11, "아메리카노", 1500, 1, true);
		fixture.menu(102, 11, "판매중단 메뉴", 3000, 0, false);
		fixture.menu(103, 10, "초코 라떼", 3300, 1, true);
		fixture.menu(104, 12, "숨은 메뉴", 3000, 0, true);
		fixture.menu(105, 13, "판매중단 메뉴", 3000, 0, false);
		fixture.menu(300, 30, "휴업 아메리카노", 1500, 0, true);

		fixture.group(1001, 101, "샷 추가", 0, 2, 2);
		fixture.group(1000, 101, "온도", 1, 1, 1);
		fixture.group(1002, 101, "판매중단 그룹", 0, 1, 3);
		fixture.option(5001, 1000, "ICE", 500, false, 2, true);
		fixture.option(5000, 1000, "HOT", 0, true, 1, true);
		fixture.option(5002, 1000, "미지근", 0, false, 0, false);
		fixture.option(5010, 1001, "1샷", 500, false, 1, true);
		fixture.option(5011, 1001, "2샷", 1000, false, 2, true);
		fixture.option(5020, 1002, "숨은 옵션", 0, false, 1, false);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void listsActiveCafesInDisplayOrder() throws Exception {
		mockMvc.perform(get("/api/cafes")).andExpectAll(
				status().isOk(),
				jsonPath("$.length()").value(1),
				jsonPath("$.items[*].cafeId").value(contains(2, 1)),
				jsonPath("$.items[0].name").value("공학관다방"),
				jsonPath("$.items[0].address").value(nullValue()),
				jsonPath("$.items[1].address").value("성남시 가상로 1"),
				jsonPath("$.items[0].length()").value(3));
	}

	@Test
	void listsActiveMenusGroupedByCategory() throws Exception {
		mockMvc.perform(get("/api/cafes/1/menus")).andExpectAll(
				status().isOk(),
				jsonPath("$.length()").value(3),
				jsonPath("$.cafeId").value(1),
				jsonPath("$.cafeName").value("가천커피"),
				// 비활성 카테고리와 활성 메뉴가 없는 카테고리는 빠진다.
				jsonPath("$.categories[*].categoryId").value(contains(11, 10)),
				jsonPath("$.categories[0].name").value("커피"),
				jsonPath("$.categories[0].menus[*].menuId").value(contains(101, 100)),
				jsonPath("$.categories[0].menus[0].name").value("아메리카노"),
				jsonPath("$.categories[0].menus[0].basePrice").value(1500),
				jsonPath("$.categories[0].menus[0].length()").value(3),
				jsonPath("$.categories[1].menus[*].menuId").value(contains(103)));
	}

	@Test
	void returnsEmptyCategoriesForCafeWithoutActiveMenus() throws Exception {
		mockMvc.perform(get("/api/cafes/2/menus")).andExpectAll(
				status().isOk(),
				jsonPath("$.cafeId").value(2),
				jsonPath("$.categories.length()").value(0));
	}

	@Test
	void returnsMenuWithActiveOptionsInDisplayOrder() throws Exception {
		mockMvc.perform(get("/api/menus/101")).andExpectAll(
				status().isOk(),
				jsonPath("$.length()").value(6),
				jsonPath("$.menuId").value(101),
				jsonPath("$.cafeId").value(1),
				jsonPath("$.categoryId").value(11),
				jsonPath("$.name").value("아메리카노"),
				jsonPath("$.basePrice").value(1500),
				// 활성 옵션이 없는 그룹은 빠진다.
				jsonPath("$.optionGroups[*].groupId").value(contains(1000, 1001)),
				jsonPath("$.optionGroups[0].name").value("온도"),
				jsonPath("$.optionGroups[0].minSelect").value(1),
				jsonPath("$.optionGroups[0].maxSelect").value(1),
				jsonPath("$.optionGroups[0].options[*].optionId").value(contains(5000, 5001)),
				jsonPath("$.optionGroups[0].options[0].name").value("HOT"),
				jsonPath("$.optionGroups[0].options[0].extraPrice").value(0),
				jsonPath("$.optionGroups[0].options[0].isDefault").value(true),
				jsonPath("$.optionGroups[0].options[0].length()").value(4),
				jsonPath("$.optionGroups[0].options[1].extraPrice").value(500),
				jsonPath("$.optionGroups[0].options[1].isDefault").value(false),
				jsonPath("$.optionGroups[1].minSelect").value(0),
				jsonPath("$.optionGroups[1].maxSelect").value(2),
				jsonPath("$.optionGroups[1].options[*].optionId").value(contains(5010, 5011)));
	}

	@Test
	void returnsMenuWithoutOptions() throws Exception {
		mockMvc.perform(get("/api/menus/103")).andExpectAll(
				status().isOk(),
				jsonPath("$.optionGroups.length()").value(0));
	}

	@ParameterizedTest
	@ValueSource(strings = { "3", "999" })
	void rejectsInactiveOrMissingCafe(String cafeId) throws Exception {
		mockMvc.perform(get("/api/cafes/" + cafeId + "/menus")).andExpectAll(error(404, "CAFE_NOT_FOUND"));
	}

	// 판매 중단 메뉴, 비활성 카테고리의 메뉴, 비활성 카페의 메뉴, 없는 메뉴
	@ParameterizedTest
	@ValueSource(strings = { "102", "104", "300", "999" })
	void rejectsInactiveOrMissingMenu(String menuId) throws Exception {
		mockMvc.perform(get("/api/menus/" + menuId)).andExpectAll(error(404, "MENU_NOT_FOUND"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "/api/cafes/abc/menus", "/api/menus/abc" })
	void rejectsNonNumericIds(String path) throws Exception {
		mockMvc.perform(get(path)).andExpectAll(error(400, "INVALID_INPUT"));
	}

	@Test
	void allowsLoggedInMembersToo() throws Exception {
		mockMvc.perform(get("/api/menus/101").with(user("kim").roles("USER"))).andExpect(status().isOk());
	}

	@Test
	void opensOnlyCatalogGetEndpointsToGuests() throws Exception {
		mockMvc.perform(get("/api/cafes/1")).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(get("/api/cafes/1/menus/101")).andExpectAll(error(401, "UNAUTHENTICATED"));
		mockMvc.perform(post("/api/cafes").with(csrf())).andExpectAll(error(401, "UNAUTHENTICATED"));
	}

	@Test
	void runsFixedNumberOfQueries() throws Exception {
		assertThat(statementsFor("/api/cafes")).isEqualTo(1);
		// 카페 확인 + 메뉴와 카테고리
		assertThat(statementsFor("/api/cafes/1/menus")).isEqualTo(2);
		// 메뉴·카테고리·카페 + 옵션과 그룹
		assertThat(statementsFor("/api/menus/101")).isEqualTo(2);
	}

	private long statementsFor(String path) throws Exception {
		statistics.clear();
		mockMvc.perform(get(path)).andExpect(status().isOk());
		return statistics.getPrepareStatementCount();
	}

	private static ResultMatcher[] error(int status, String code) {
		return new ResultMatcher[] {
				status().is(status),
				jsonPath("$.code").value(code),
				jsonPath("$.length()").value(2) };
	}

}
