package com.miri.backend.global.config;

import static com.miri.backend.participation.OrderTestData.item;
import static com.miri.backend.participation.OrderTestData.order;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.stream.StreamSupport;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.networknt.schema.Schema;
import com.networknt.schema.SchemaRegistry;
import com.networknt.schema.SpecificationVersion;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@SpringBootTest
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
class OpenApiResponseSchemaTests {

	private static final String RECRUITMENTS = "/api/recruitments";

	private static final String RECRUITMENT_PATH = "/paths/~1api~1recruitments";

	private static final SchemaRegistry SCHEMAS = SchemaRegistry.withDefaultDialect(SpecificationVersion.DRAFT_2020_12);

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private JsonMapper jsonMapper;

	private RecruitmentFixture fixture;

	private MockMvc mockMvc;

	private JsonNode spec;

	private long hostId;

	@BeforeEach
	void setUp() throws Exception {
		fixture = new RecruitmentFixture(jdbcTemplate);
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		spec = body(mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn());

		hostId = fixture.member("openapi-host@example.com", "host");
		OrderTestData.catalog(jdbcTemplate);
	}

	@AfterEach
	void cleanUp() {
		fixture.deleteAll();
	}

	@Test
	void validatesCreatedRecruitmentWithNullFields() throws Exception {
		JsonNode created = body(createRecruitment());
		for (String field : List.of("closedAt", "purchaseStartedAt", "confirmedAt", "completedAt", "cancelledAt",
				"cancelReason", "notice")) {
			assertThat(created.path(field).isNull()).as(field).isTrue();
		}
		assertThat(responseSchema(RECRUITMENT_PATH + "/post/responses/201").validate(created)).isEmpty();
	}

	@Test
	void validatesMyOrderBeforePurchaseConfirmation() throws Exception {
		long id = body(createRecruitment()).required("recruitmentId").asLong();
		String myOrder = RECRUITMENTS + "/" + id + "/participations/me";
		mockMvc.perform(put(myOrder).with(member()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(order(item(101, 1)))).andExpect(status().isOk());

		JsonNode response = body(mockMvc.perform(get(myOrder).with(member())).andExpect(status().isOk()).andReturn());
		assertThat(response.path("purchase").isNull()).isTrue();
		assertThat(responseSchema(RECRUITMENT_PATH + "~1{recruitmentId}~1participations~1me/get/responses/200")
				.validate(response)).isEmpty();
	}

	@Test
	void validatesMyActivityBeforePurchaseConfirmation() throws Exception {
		long id = body(createRecruitment()).required("recruitmentId").asLong();
		JsonNode response = body(mockMvc.perform(get("/api/members/me/recruitments").param("relation", "hosted")
				.with(member())).andExpect(status().isOk()).andReturn());

		assertThat(response.at("/items/0/recruitmentId").asLong()).isEqualTo(id);
		assertThat(response.at("/items/0/nothingToDeliver").isNull()).isTrue();
		assertThat(responseSchema("/paths/~1api~1members~1me~1recruitments/get/responses/200")
				.validate(response)).isEmpty();
	}

	@Test
	void documentsOtherNullableDtoProperties() {
		Map<String, List<String>> nullableProperties = Map.of(
				"CafeListResponseItem", List.of("address"),
				"MyPurchase", List.of("requestedAmount"),
				"ItemResult", List.of("actualQuantity", "shortageReason"),
				"Participant", List.of("requestedAmount"),
				"PurchaseSheetResponseItem", List.of("actualQuantity", "shortageReason"),
				"PurchaseItemsRequestItem", List.of("shortageReason"));
		nullableProperties.forEach((component, properties) -> properties.forEach(property -> {
			String pointer = "/components/schemas/" + component + "/properties/" + property;
			Schema schema = schemaFor(spec.requiredAt(pointer));
			assertThat(schema.validate(jsonMapper.getNodeFactory().nullNode())).as(pointer).isEmpty();
			assertThat(schema.validate(jsonMapper.createArrayNode())).as(pointer).isNotEmpty();
		}));
	}

	@Test
	void keepsRequiredPropertiesIndependentOfNullability() {
		JsonNode cancelRequest = spec.requiredAt("/components/schemas/CancelRequest");
		assertThat(cancelRequest.required("required")).extracting(JsonNode::asString).containsExactly("reason");

		Schema schema = schemaFor(cancelRequest);
		assertThat(schema.validate(jsonMapper.readTree("""
				{"reason":"일정 변경","confirmNoPurchase":null}
				"""))).isEmpty();
		assertThat(schema.validate(jsonMapper.readTree("""
				{"reason":"일정 변경"}
				"""))).isEmpty();
		assertThat(schema.validate(jsonMapper.readTree("""
				{"confirmNoPurchase":true}
				"""))).isNotEmpty();
		assertThat(schema.validate(jsonMapper.readTree("""
				{"reason":null}
				"""))).isNotEmpty();
	}

	@Test
	void documentsLocationReturnedOnCreation() throws Exception {
		MvcResult created = createRecruitment();
		long id = body(created).required("recruitmentId").asLong();
		assertThat(created.getResponse().getHeader(HttpHeaders.LOCATION)).isEqualTo(RECRUITMENTS + "/" + id);

		JsonNode location = spec.at(RECRUITMENT_PATH + "/post/responses/201/headers/Location");
		assertThat(location.path("required").asBoolean()).isTrue();
		assertThat(location.at("/schema/type").asString()).isEqualTo("string");
		assertThat(location.at("/schema/format").asString()).isEqualTo("uri-reference");
	}

	@Test
	void documentsDefaultScopeThatReturnsOpenRecruitments() throws Exception {
		long closedId = body(createRecruitment()).required("recruitmentId").asLong();
		mockMvc.perform(post(RECRUITMENTS + "/" + closedId + "/close").with(member()).with(csrf()))
				.andExpect(status().isOk());
		long openId = body(createRecruitment()).required("recruitmentId").asLong();

		JsonNode defaultScope = body(mockMvc.perform(get(RECRUITMENTS)).andExpect(status().isOk()).andReturn());
		JsonNode explicitOpen = body(mockMvc.perform(get(RECRUITMENTS).param("scope", "open"))
				.andExpect(status().isOk()).andReturn());
		assertThat(defaultScope.required("items")).extracting(item -> item.required("recruitmentId").asLong())
				.containsExactly(openId);
		assertThat(defaultScope).isEqualTo(explicitOpen);

		JsonNode scope = StreamSupport.stream(spec.requiredAt(RECRUITMENT_PATH + "/get/parameters").spliterator(), false)
				.filter(parameter -> "scope".equals(parameter.path("name").asString())).findFirst().orElseThrow();
		assertThat(scope.at("/schema/default").asString()).isEqualTo("open");
	}

	private MvcResult createRecruitment() throws Exception {
		OffsetDateTime deadline = OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(30).truncatedTo(ChronoUnit.SECONDS);
		return mockMvc.perform(post(RECRUITMENTS).with(member()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("""
						{"title":"커피 사러 가요","cafeId":%d,"pickupPlace":"AI공학관",
						 "deadlineAt":"%s","expectedReturnAt":"%s","maxQuantity":6}
						""".formatted(OrderTestData.CAFE, deadline, deadline.plusMinutes(30))))
				.andExpect(status().isCreated()).andReturn();
	}

	private JsonNode body(MvcResult result) throws Exception {
		return jsonMapper.readTree(result.getResponse().getContentAsByteArray());
	}

	private Schema responseSchema(String responsePointer) {
		return schemaFor(spec.requiredAt(responsePointer + "/content/application~1json/schema"));
	}

	private Schema schemaFor(JsonNode schema) {
		// 응답 스키마를 검증 루트로 쓰면서 문서 내부의 $ref 경로를 유지한다.
		ObjectNode root = jsonMapper.createObjectNode();
		root.set("components", spec.required("components"));
		root.putArray("allOf").add(schema);
		return SCHEMAS.getSchema(root);
	}

	private RequestPostProcessor member() {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(hostId), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

}
