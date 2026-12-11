package com.miri.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.ActorBinding;
import com.miri.backend.global.security.MemberPrincipal;

import io.swagger.v3.core.util.Json31;
import io.swagger.v3.core.util.Yaml31;
import jakarta.validation.Validator;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * local 프로필의 OpenAPI 명세와 Swagger UI. 명세의 경로·보안 표시가 실제 구현과 같은지 실제 요청으로 확인한다.
 */
@SpringBootTest
@ActiveProfiles("local")
@Import(TestcontainersConfiguration.class)
class OpenApiDocsTests {

	private static final String RECEIPT_PATH = "/api/recruitments/{recruitmentId}/receipt";

	private static final String PAYMENT_PATH = "/api/recruitments/{recruitmentId}/payments";

	private static final Set<String> TAGS = Set.of("인증", "회원", "카페·메뉴", "모집", "참여·주문", "구매", "영수증", "결제", "내 활동",
			"기여 포인트", "픽업 실적", "거래 신고");

	/** 컨트롤러가 없고 Spring Security 필터가 처리하는 API. */
	private static final Set<String> FILTER_OPERATIONS = Set.of("POST /api/auth/login", "POST /api/auth/logout");

	private static final Set<String> ACTOR_BOUND_OPERATIONS = Set.of(
			"POST /api/recruitments",
			"GET /api/recruitments/{recruitmentId}", "PUT /api/recruitments/{recruitmentId}",
			"POST /api/recruitments/{recruitmentId}/close", "POST /api/recruitments/{recruitmentId}/cancel",
			"PUT /api/recruitments/{recruitmentId}/notice", "PATCH /api/recruitments/{recruitmentId}/expected-return",
			"GET /api/recruitments/{recruitmentId}/participations/me",
			"PUT /api/recruitments/{recruitmentId}/participations/me",
			"DELETE /api/recruitments/{recruitmentId}/participations/me", "GET /api/recruitments/{recruitmentId}/orders",
			"POST /api/recruitments/{recruitmentId}/purchase/start", "GET /api/recruitments/{recruitmentId}/purchase",
			"PATCH /api/recruitments/{recruitmentId}/purchase/items",
			"POST /api/recruitments/{recruitmentId}/purchase/apply-all",
			"PATCH /api/recruitments/{recruitmentId}/purchase/amounts",
			"POST /api/recruitments/{recruitmentId}/purchase/confirm", "POST /api/recruitments/{recruitmentId}/complete",
			"PUT " + RECEIPT_PATH, "GET " + RECEIPT_PATH, "GET " + RECEIPT_PATH + "/image",
			"POST " + RECEIPT_PATH + "/analyses", "GET " + RECEIPT_PATH + "/analyses/{analysisId}",
			"PATCH " + RECEIPT_PATH + "/analyses/{analysisId}/lines",
			"PATCH " + RECEIPT_PATH + "/analyses/{analysisId}/reviews",
			"POST " + PAYMENT_PATH, "POST " + PAYMENT_PATH + "/{orderId}/confirm", "GET " + PAYMENT_PATH + "/me",
			"POST " + PAYMENT_PATH + "/sync", "POST " + PAYMENT_PATH + "/me/cancel", "GET " + PAYMENT_PATH,
			"POST /api/recruitments/{recruitmentId}/participations/me/pickup-confirmation",
			"POST /api/recruitments/{recruitmentId}/participations/me/pickup-issue",
			"GET /api/members/me/recruitments", "PATCH /api/members/me/nickname",
			"GET /api/members/me/contribution-points", "GET /api/members/me/pickup-stats",
			"GET /api/recruitments/{recruitmentId}/pickup-stats/host",
			"POST /api/recruitments/{recruitmentId}/trade-reports");

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	@Qualifier("requestMappingHandlerMapping")
	private RequestMappingHandlerMapping handlerMapping;

	@Autowired
	private JsonMapper jsonMapper;

	@Autowired
	private Validator validator;

	private MockMvc mockMvc;

	private JsonNode spec;

	@BeforeEach
	void setUp() throws Exception {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
		String body = mockMvc.perform(get("/v3/api-docs")).andExpect(status().isOk()).andReturn().getResponse()
				.getContentAsString();
		spec = jsonMapper.readTree(body);
	}

	@Test
	void servesSwaggerUiWithoutLogin() throws Exception {
		mockMvc.perform(get("/swagger-ui.html")).andExpect(redirectedUrl("/swagger-ui/index.html"));
		mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
		mockMvc.perform(get("/v3/api-docs/swagger-config")).andExpectAll(status().isOk(),
				jsonPath("$.url").value("/v3/api-docs"));
	}

	@Test
	void servesSameOpenApiAsYamlWithoutLogin() throws Exception {
		byte[] yaml = mockMvc.perform(get("/v3/api-docs.yaml")).andExpectAll(status().isOk(),
				content().contentTypeCompatibleWith("application/vnd.oai.openapi")).andReturn().getResponse()
				.getContentAsByteArray();

		assertThat(Yaml31.mapper().readTree(yaml)).isEqualTo(Json31.mapper().readTree(spec.toString()));
	}

	// 문서 경로는 GET만 공개한다. 다른 메서드는 CSRF 토큰이 있어도 거부한다.
	@Test
	void opensOnlyGetOnDocsPaths() throws Exception {
		mockMvc.perform(post("/v3/api-docs").with(csrf())).andExpect(status().isForbidden());
		mockMvc.perform(post("/v3/api-docs.yaml").with(member()).with(csrf())).andExpect(status().isForbidden());
	}

	// 명세의 API는 /api 아래의 컨트롤러 API와 로그인·로그아웃뿐이다. 빠지거나 더해진 API가 없다.
	@Test
	void documentsExactlyTheImplementedApis() {
		Set<String> implemented = new TreeSet<>(FILTER_OPERATIONS);
		for (RequestMappingInfo info : handlerMapping.getHandlerMethods().keySet()) {
			for (String path : info.getPathPatternsCondition().getPatternValues()) {
				if (path.startsWith("/api/")) {
					info.getMethodsCondition().getMethods().forEach(method -> implemented.add(method + " " + path));
				}
			}
		}

		assertThat(new TreeSet<>(operations().keySet())).isEqualTo(implemented);
	}

	@Test
	void groupsEveryOperationByDomainWithSummary() {
		List<String> tagOrder = new ArrayList<>();
		spec.get("tags").forEach(tag -> tagOrder.add(tag.get("name").asString()));
		assertThat(tagOrder).containsExactly("인증", "회원", "카페·메뉴", "모집", "참여·주문", "구매", "영수증", "결제", "내 활동",
				"기여 포인트", "픽업 실적", "거래 신고");

		operations().forEach((name, operation) -> {
			assertThat(operation.get("tags")).as(name).hasSize(1);
			assertThat(TAGS).as(name).contains(operation.get("tags").get(0).asString());
			assertThat(operation.path("summary").asString()).as(name).isNotBlank();
		});
	}

	// 영수증 등록·교체는 201·200을 문서화한다. 본문이 있는 성공 응답은 각 MIME의 스키마를 갖는다.
	@Test
	void describesSuccessResponseWithSchema() {
		operations().forEach((name, operation) -> {
			List<String> success = operation.get("responses").propertyNames().stream()
					.filter(code -> code.startsWith("2")).toList();
			if (name.equals("PUT " + RECEIPT_PATH)) {
				assertThat(success).as(name).containsExactlyInAnyOrder("200", "201");
			} else if (name.equals("POST " + RECEIPT_PATH + "/analyses")) {
				// 신규·진행 중 재전송 202, 끝난 요청의 재전송 200(계약서 §4).
				assertThat(success).as(name).containsExactlyInAnyOrder("200", "202");
			} else if (name.equals("POST " + PAYMENT_PATH + "/{orderId}/confirm")) {
				// 결제 완료 200, 결과 미확정 202(결제 정책 8장 A2).
				assertThat(success).as(name).containsExactlyInAnyOrder("200", "202");
			} else {
				assertThat(success).as(name).hasSize(1);
			}
			for (String code : success) {
				JsonNode content = operation.get("responses").get(code).path("content");
				if (name.equals("GET " + RECEIPT_PATH + "/image")) {
					assertThat(content.propertyNames()).containsExactlyInAnyOrder("image/jpeg", "image/png");
					content.forEach(type -> assertThat(type.at("/schema/format").asString()).isEqualTo("binary"));
				} else if (!code.equals("204")) {
					assertThat(content.at("/application~1json/schema").isMissingNode()).as(name).isFalse();
				}
			}
		});
	}

	@Test
	void describesReceiptMultipartAndIdempotencyKey() {
		JsonNode upload = operations().get("PUT " + RECEIPT_PATH);
		JsonNode schema = upload.at("/requestBody/content/multipart~1form-data/schema");
		if (schema.has("$ref")) {
			schema = spec.at(schema.get("$ref").asString().substring(1));
		}
		assertThat(schema.path("required")).extracting(JsonNode::asString)
				.containsExactlyInAnyOrder("image", "expectedRevision");
		assertThat(schema.at("/properties/image/format").asString()).isEqualTo("binary");
		assertThat(schema.at("/properties/expectedRevision/type").asString()).isEqualTo("string");
		assertThat(upload.path("parameters")).anySatisfy(parameter -> {
			assertThat(parameter.path("name").asString()).isEqualTo("Idempotency-Key");
			assertThat(parameter.path("in").asString()).isEqualTo("header");
			assertThat(parameter.path("required").asBoolean()).isTrue();
		});
	}

	// 모든 오류 응답의 본문은 {"code","message"}다.
	@Test
	void describesErrorsWithErrorResponse() {
		operations().forEach((name, operation) -> operation.get("responses").properties().forEach(response -> {
			if (response.getKey().charAt(0) >= '4') {
				assertThat(response.getValue().at("/content/application~1json/schema/$ref").asString()).as(name)
						.isEqualTo("#/components/schemas/ErrorResponse");
				assertThat(response.getValue().get("description").asString()).as(name).contains("`");
			}
		}));
	}

	/**
	 * 명세의 보안 표시가 SecurityConfig와 같은지 실제 요청으로 확인한다. 세션을 요구하는 API는 비로그인 요청이 401이고, 그 밖의
	 * API는 401 UNAUTHENTICATED가 아니다. 변경 요청은 CSRF 토큰이 없으면 403 INVALID_CSRF_TOKEN이다.
	 */
	@Test
	void marksSecurityAsEnforced() throws Exception {
		for (Map.Entry<String, JsonNode> entry : operations().entrySet()) {
			String[] key = entry.getKey().split(" ");
			HttpMethod method = HttpMethod.valueOf(key[0]);
			String path = key[1].replaceAll("\\{[^}]+}", "999999");
			Set<String> required = new HashSet<>();
			entry.getValue().path("security").forEach(item -> item.propertyNames().forEach(required::add));

			MockHttpServletRequestBuilder anonymousRequest = request(method, path).with(csrf());
			if (!required.contains(OpenApiConfig.SESSION) && ACTOR_BOUND_OPERATIONS.contains(entry.getKey())) {
				anonymousRequest.header(ActorBinding.EXPECTED_ACTOR, "guest");
			}
			MvcResult anonymous = mockMvc.perform(withBody(anonymousRequest, method)).andReturn();
			if (required.contains(OpenApiConfig.SESSION)) {
				assertThat(anonymous.getResponse().getStatus()).as(entry.getKey()).isEqualTo(401);
			}
			else {
				assertThat(anonymous.getResponse().getContentAsString()).as(entry.getKey())
						.doesNotContain("UNAUTHENTICATED");
			}

			assertThat(required.contains(OpenApiConfig.CSRF)).as(entry.getKey()).isEqualTo(method != HttpMethod.GET);
			if (method != HttpMethod.GET) {
				mockMvc.perform(withBody(request(method, path).with(member()), method)).andExpectAll(
						status().isForbidden(), jsonPath("$.code").value("INVALID_CSRF_TOKEN"));
			}
		}
	}

	@Test
	void documentsActorBindingForAccountSensitiveOperations() {
		Map<String, JsonNode> documentedOperations = operations();
		assertThat(documentedOperations.keySet()).containsAll(ACTOR_BOUND_OPERATIONS);
		documentedOperations.forEach((name, operation) -> {
			boolean actorBound = ACTOR_BOUND_OPERATIONS.contains(name);
			List<JsonNode> actorHeaders = new ArrayList<>();
			operation.path("parameters").forEach(parameter -> {
				if (ActorBinding.EXPECTED_ACTOR.equals(parameter.path("name").asString())) {
					actorHeaders.add(parameter);
				}
			});
			assertThat(actorHeaders).as(name).hasSize(actorBound ? 1 : 0);
			if (actorBound) {
				JsonNode header = actorHeaders.getFirst();
				assertThat(header.path("in").asString()).as(name).isEqualTo("header");
				assertThat(header.path("required").asBoolean()).as(name).isTrue();
				assertThat(header.at("/schema/type").asString()).as(name).isEqualTo("string");
				assertThat(operation.at("/responses/400/description").asString()).as(name)
						.contains("`INVALID_EXPECTED_ACTOR`");
				assertThat(operation.at("/responses/409/description").asString()).as(name).contains("`ACCOUNT_CHANGED`");
			}
			operation.path("responses").properties().forEach(response -> {
				if (response.getKey().startsWith("2")) {
					JsonNode responseHeaders = response.getValue().path("headers");
					assertThat(responseHeaders.has(ActorBinding.ACTUAL_ACTOR)).as(name).isEqualTo(actorBound);
					if (actorBound) {
						assertThat(responseHeaders.get(ActorBinding.ACTUAL_ACTOR).path("required").asBoolean())
								.as(name).isTrue();
						assertThat(responseHeaders.at("/" + HttpHeaders.CACHE_CONTROL + "/schema/example").asString())
								.as(name).isEqualTo("no-store");
					}
				}
			});
		});
	}

	@Test
	void declaresSessionAndCsrfSchemes() {
		JsonNode schemes = spec.at("/components/securitySchemes");
		assertThat(schemes.at("/session/in").asString()).isEqualTo("cookie");
		assertThat(schemes.at("/session/name").asString()).isEqualTo("JSESSIONID");
		assertThat(schemes.at("/csrf/in").asString()).isEqualTo("header");
		assertThat(schemes.at("/csrf/name").asString()).isEqualTo(OpenApiConfig.CSRF_HEADER);
	}

	// 명세의 헤더 이름이 실제 발급되는 CSRF 헤더 이름과 같다.
	@Test
	void matchesIssuedCsrfHeaderName() throws Exception {
		mockMvc.perform(get("/api/auth/csrf")).andExpect(jsonPath("$.headerName").value(OpenApiConfig.CSRF_HEADER));
	}

	// 로그인은 폼 본문(email, password)이고 응답은 memberId다.
	@Test
	void documentsFormLogin() {
		JsonNode login = spec.at("/paths/~1api~1auth~1login/post");
		JsonNode form = login.at("/requestBody/content/application~1x-www-form-urlencoded/schema");
		assertThat(form.get("required")).extracting(JsonNode::asString).containsExactly("email", "password");
		assertThat(login.at("/responses/200/content/application~1json/schema/properties").propertyNames())
				.containsExactly("memberId");
		assertThat(login.at("/responses/429/headers/Retry-After").isMissingNode()).isFalse();
		assertThat(spec.at("/paths/~1api~1auth~1logout/post/responses").propertyNames()).contains("204");
	}

	// 인증 주체, CSRF 토큰 객체, 서블릿 객체를 요청 파라미터나 스키마로 드러내지 않는다.
	@Test
	void hidesInternalTypes() {
		assertThat(spec.at("/components/schemas").propertyNames()).noneMatch(name -> name.contains("Principal")
				|| name.endsWith("CsrfToken") || name.contains("Servlet") || name.contains("Authentication"));
		operations().forEach((name, operation) -> operation.path("parameters").forEach(parameter -> {
			String parameterName = parameter.path("name").asString();
			if (ActorBinding.EXPECTED_ACTOR.equals(parameterName)
					|| ((name.equals("PUT " + RECEIPT_PATH) || name.equals("POST " + RECEIPT_PATH + "/analyses"))
							&& "Idempotency-Key".equals(parameterName))) {
				assertThat(parameter.path("in").asString()).as(name).isEqualTo("header");
			} else {
				assertThat(parameter.path("in").asString()).as(name).isIn("path", "query");
			}
		}));
		assertThat(spec.at("/paths/~1api~1auth~1csrf/get/parameters").isMissingNode()).isTrue();
		assertThat(spec.at("/components/schemas/MemberResponse/properties").propertyNames())
				.doesNotContain("password", "passwordHash");
	}

	// 같은 이름의 중첩 DTO(Item, Option)가 서로 덮어쓰지 않는다.
	@Test
	void keepsNestedSchemasDistinct() {
		assertThat(spec.at("/components/schemas").propertyNames()).contains("OrderRequestItem",
				"PurchaseItemsRequestItem", "PurchaseAmountsRequestItem", "MyOrderResponseOption",
				"PurchaseSheetResponseOption", "MenuDetailResponseOption").doesNotContain("Item", "Option");
	}

	// 요청 예시가 명세에 들어 있고, 실제 DTO로 역직렬화되며 Bean Validation을 통과한다.
	@Test
	void providesValidRequestExamples() {
		OpenApiConfig.REQUEST_EXAMPLES.forEach((type, example) -> {
			JsonNode documented = spec.at("/components/schemas/" + type.getSimpleName() + "/example");
			assertThat(documented.isObject()).as(type.getSimpleName()).isTrue();
			Object request = jsonMapper.readValue(example, type);
			assertThat(validator.validate(request)).as(type.getSimpleName()).isEmpty();
		});
	}

	private Map<String, JsonNode> operations() {
		Map<String, JsonNode> operations = new TreeMap<>();
		spec.get("paths").properties().forEach(path -> path.getValue().properties()
				.forEach(operation -> operations.put(operation.getKey().toUpperCase() + " " + path.getKey(),
						operation.getValue())));
		return operations;
	}

	private static MockHttpServletRequestBuilder withBody(MockHttpServletRequestBuilder builder, HttpMethod method) {
		return method == HttpMethod.GET ? builder : builder.contentType(MediaType.APPLICATION_JSON).content("{}");
	}

	private static RequestPostProcessor member() {
		return authentication(UsernamePasswordAuthenticationToken.authenticated(new MemberPrincipal(1L), null,
				AuthorityUtils.createAuthorityList("ROLE_USER")));
	}

}
