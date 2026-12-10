package com.miri.backend.global.config;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.utils.SpringDocUtils;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfToken;

import com.miri.backend.global.security.ActorBinding;
import com.miri.backend.member.dto.NicknameChangeRequest;
import com.miri.backend.member.dto.SignupRequest;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.ExpectedReturnRequest;
import com.miri.backend.recruitment.dto.NoticeRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;

import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.RequestBody;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.tags.Tag;

/**
 * OpenAPI 명세와 Swagger UI(springdoc). {@code springdoc.api-docs.enabled=true}일 때만 등록한다. 기본 설정(application.yaml)은
 * false이고 local 프로필만 켜므로 운영 환경에서는 문서 경로가 없고 기존 보안 규칙(그 밖의 경로 거부)이 그대로 적용된다.
 *
 * <p>
 * 보안 규칙은 바꾸지 않는다. 문서 경로(명세 JSON·YAML, Swagger UI 정적 파일)의 GET만 별도 필터 체인에서 공개하고, Swagger UI에서 호출하는
 * API는 기존 체인의 세션 인증과 CSRF 검사를 그대로 거친다. 세션 쿠키는 같은 출처라 브라우저가 보내고, CSRF 토큰은 사용자가
 * {@code GET /api/auth/csrf}로 받아 Authorize에 넣는다.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("springdoc.api-docs.enabled")
public class OpenApiConfig {

	static final String SESSION = "session";

	static final String CSRF = "csrf";

	static final String CSRF_HEADER = "X-CSRF-TOKEN";

	private static final String ERROR_RESPONSE = "ErrorResponse";

	private static final String AUTH_TAG = "인증";

	private static final String ACTOR_PATTERN = "^(guest|[1-9][0-9]{0,18})$";

	/** 로그인 없이 호출할 수 있는 API. SecurityConfig의 공개 규칙과 같아야 한다(OpenApiDocsTests가 실제 응답으로 확인). */
	static final Set<String> PUBLIC_OPERATIONS = Set.of("GET /api/auth/csrf", "POST /api/auth/signup",
			"POST /api/auth/login", "POST /api/auth/logout", "GET /api/cafes", "GET /api/cafes/{cafeId}/menus",
			"GET /api/menus/{menuId}", "GET /api/recruitments", "GET /api/recruitments/{recruitmentId}");

	/** 요청 본문 예시. 스키마 예시로 넣어 Swagger UI의 Example Value와 Try it out 기본값이 된다. */
	static final Map<Class<?>, String> REQUEST_EXAMPLES = requestExamples();

	static {
		// CsrfController의 CsrfToken 인자는 Spring Security가 넣는 값이다. 요청 파라미터로 드러내지 않는다.
		SpringDocUtils.getConfig().addRequestWrapperToIgnore(CsrfToken.class);
	}

	private static final String DESCRIPTION = """
			MIRI(카페 공동 주문·픽업 모집) 백엔드 API다. 로컬 개발(`local` 프로필)에서만 열린다.

			## 인증과 CSRF
			세션 쿠키(`JSESSIONID`)로 인증한다. 변경 요청(POST, PUT, PATCH, DELETE)에는 `X-CSRF-TOKEN` 헤더가 필요하다.
			토큰은 세션에 저장되므로 같은 브라우저 세션에서만 쓸 수 있다. 쿠키는 브라우저가 자동으로 보내므로 입력하지 않는다.

			1. `GET /api/auth/csrf`를 실행해 응답의 `token`을 복사한다.
			2. 오른쪽 위 **Authorize**에서 `csrf`에 토큰을 넣는다.
			3. `POST /api/auth/signup`으로 가입한다. 비로그인 상태에서만 할 수 있고, 가입해도 로그인되지 않는다.
			4. `POST /api/auth/login`으로 로그인한다. 로그인하면 세션 ID와 CSRF 토큰이 바뀐다.
			5. 다시 `GET /api/auth/csrf`로 토큰을 받고, Authorize에서 `csrf`를 Logout한 뒤 새 토큰을 넣는다.
			6. 인증이 필요한 API(자물쇠 표시)를 호출한다.
			7. `POST /api/auth/logout`으로 로그아웃한다. 세션이 없어지므로 이후 변경 요청에는 새 토큰이 필요하다.

			## 요청 계정 확인
			필수 헤더 `X-Miri-Expected-Actor`가 표시된 API에서는 **Try it out**의 해당 입력란에 값을 한 번 넣는다.
			로그인했다면 `GET /api/members/me`의 `memberId`를 10진수 문자열로 넣는다. 비로그인 모집 상세 조회에는 `guest`를 넣는다.
			회원 ID는 1부터 9223372036854775807까지이며 앞의 0, 부호, 공백을 허용하지 않는다.
			이 헤더는 모집 작성·상세·변경, 참여·주문, 구매·픽업, 영수증 등록·교체·조회, 내 활동·기여 포인트 조회와 닉네임 변경에 필요하다.
			모집 목록, 카페·메뉴 조회, 가입·로그인·로그아웃·CSRF 토큰 발급과 내 정보 조회에서는 생략한다.

			세션 인증·기본 접근 제어·CSRF 검사를 통과하면 서버가 기대한 계정과 실제 인증 주체를 비교한다.
			계정이 다르면 컨트롤러 실행 전에 409 `ACCOUNT_CHANGED`를 반환한다. 일치하면 담당자 등 도메인 권한을 검증한다.
			성공 응답(204 포함)의 `X-Miri-Actor`는 서버가 확인한 회원 ID 또는 `guest`다.
			`Cache-Control: no-store`로 해당 응답의 캐시 저장을 금지한다.

			## 오류 응답
			오류는 `{"code", "message"}`다. 클라이언트는 `code`로 구분한다. 각 API에는 그 API의 주요 오류만 적었다.

			| 상태 | code | 상황 |
			|---|---|---|
			| 400 | `INVALID_INPUT` | 잘못된 JSON, 필수값 누락, 타입이 다른 값(예: 숫자 자리의 문자열), 숫자가 아닌 경로 ID |
			| 400 | `INVALID_EXPECTED_ACTOR` | 기대 계정 헤더 누락, 중복 또는 값 형식 오류 |
			| 401 | `UNAUTHENTICATED` | 로그인하지 않았거나 세션이 만료됨 |
			| 403 | `INVALID_CSRF_TOKEN` | CSRF 토큰 누락, 불일치, 세션 만료. 토큰을 다시 발급받는다 |
			| 403 | `ACCESS_DENIED` | 권한 없음(예: 담당자가 아님) |
			| 409 | `ACCOUNT_CHANGED` | 기대 계정과 실제 인증 주체가 다름 |
			| 503 | `SERVICE_UNAVAILABLE` | 모집글 잠금 대기 초과, 교착. 잠시 후 다시 시도한다 |
			| 500 | `INTERNAL_ERROR` | 예상하지 못한 오류 |

			404, 405, 415 등 프레임워크 오류의 code는 HTTP 상태 이름(`NOT_FOUND` 등)이다.

			## 시각
			요청은 오프셋이 있는 ISO-8601 문자열(예: `2026-12-01T14:30:00+09:00`), 응답은 UTC(`2026-12-01T05:30:00Z`)다.
			""";

	@Bean
	OpenAPI miriOpenApi() {
		return new OpenAPI()
				.info(new Info().title("MIRI API").version("v1").description(DESCRIPTION))
				// 화면의 도메인 순서. 각 컨트롤러의 @Tag 이름과 같다.
				.tags(List.of(tag(AUTH_TAG, "CSRF 토큰, 회원가입, 로그인, 로그아웃"), tag("회원", "내 정보"),
						tag("카페·메뉴", "카페 지점과 메뉴 조회. 비로그인 가능"), tag("모집", "모집글 작성·조회·수정·마감·취소, 공지, 복귀 시각"),
						tag("참여·주문", "내 주문 교체·철회·조회, 담당자의 주문 취합"), tag("구매", "구매 시작, 실제 구매 결과, 요청 금액, 확정, 픽업 완료"),
						tag("영수증", "영수증 이미지 등록·교체·조회"), tag("결제", "결제 필수 모집의 토스페이먼츠 테스트 결제(실제 돈 이동 없음)"),
						tag("내 활동", "작성하거나 참여한 모집 목록"),
						tag("기여 포인트", "결제 필수 모집 참여 예약과 구매 담당자 적립(현금성 없음)"),
						tag("픽업 실적", "수령 확인 기준 픽업 제공·수령 누적 횟수"),
						tag("거래 신고", "결제 거래 당사자 사이의 일반 신고 접수(심사·제재 없음)")))
				.components(new Components()
						.addSecuritySchemes(SESSION, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
								.in(SecurityScheme.In.COOKIE).name("JSESSIONID")
								.description("로그인하면 서버가 발급하는 세션 쿠키다. 브라우저가 자동으로 보내므로 입력하지 않는다."))
						.addSecuritySchemes(CSRF, new SecurityScheme().type(SecurityScheme.Type.APIKEY)
								.in(SecurityScheme.In.HEADER).name(CSRF_HEADER)
								.description("`GET /api/auth/csrf`의 `token`. 로그인·로그아웃 뒤에는 다시 받는다.")));
	}

	/** 문서 경로의 GET만 공개한다. 다른 메서드는 거부한다. API 경로는 이 체인에 해당하지 않으므로 기존 체인이 처리한다. */
	@Bean
	@Order(Ordered.HIGHEST_PRECEDENCE)
	SecurityFilterChain apiDocsSecurityFilterChain(HttpSecurity http) throws Exception {
		return http.securityMatcher("/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/**",
				"/swagger-ui.html", "/swagger-ui/**")
				.authorizeHttpRequests(authorize -> authorize.requestMatchers(HttpMethod.GET).permitAll()
						.anyRequest().denyAll())
				.requestCache(AbstractHttpConfigurer::disable)
				.build();
	}

	@Bean
	OpenApiCustomizer miriOpenApiCustomizer() {
		return openApi -> {
			Components components = openApi.getComponents();
			components.addSchemas(ERROR_RESPONSE, new ObjectSchema().addProperty("code", new StringSchema().example("INVALID_INPUT"))
					.addProperty("message", new StringSchema().example("입력값을 확인해 주세요."))
					.required(List.of("code", "message")));
			addLoginAndLogout(openApi);
			openApi.getPaths().forEach((path, item) -> item.readOperationsMap()
					.forEach((method, operation) -> secure(path, method, operation)));
			REQUEST_EXAMPLES.forEach((type, example) -> {
				Schema<?> schema = components.getSchemas().get(type.getSimpleName());
				if (schema != null) {
					schema.setExample(parse(example));
				}
			});
		};
	}

	/** 보안 규칙에 맞춰 세션·CSRF 요구와 공통 오류를 넣고, 모든 오류 응답의 본문을 ErrorResponse로 둔다. */
	private static void secure(String path, PathItem.HttpMethod method, Operation operation) {
		boolean session = !PUBLIC_OPERATIONS.contains(method + " " + path);
		boolean csrf = method != PathItem.HttpMethod.GET;
		SecurityRequirement requirement = new SecurityRequirement();
		if (session) {
			requirement.addList(SESSION);
		}
		if (csrf) {
			requirement.addList(CSRF);
		}
		if (!requirement.isEmpty()) {
			operation.addSecurityItem(requirement);
		}
		ApiResponses responses = operation.getResponses();
		if (session) {
			addError(responses, "401", "`UNAUTHENTICATED` 로그인하지 않았거나 세션이 만료됨");
		}
		if (csrf) {
			addError(responses, "403", "`INVALID_CSRF_TOKEN` CSRF 토큰 누락·불일치. 토큰을 다시 발급받는다");
		}
		// 모집글 행을 잠그는 변경 요청은 잠금 대기 초과와 교착을 503으로 응답한다.
		if (csrf && path.startsWith("/api/recruitments")) {
			addError(responses, "503", "`SERVICE_UNAVAILABLE` 모집글 잠금 대기 초과, 교착");
		}
		if (ActorBinding.applies(method.name(), path)) {
			documentActorBinding(operation, responses);
		}
		// springdoc은 본문을 지정하지 않은 @ApiResponse에도 메서드 반환 타입을 넣으므로 오류 응답은 항상 덮어쓴다.
		responses.forEach((code, response) -> {
			if (code.charAt(0) >= '4') {
				response.setContent(json(new Schema<>().$ref("#/components/schemas/" + ERROR_RESPONSE)));
			}
		});
	}

	private static void documentActorBinding(Operation operation, ApiResponses responses) {
		operation.addParametersItem(new Parameter().name(ActorBinding.EXPECTED_ACTOR).in("header").required(true)
				.description("기대한 요청 계정. 헤더 값 한 개에 `guest` 또는 1~9223372036854775807의 10진수 회원 ID를 넣는다. "
						+ "회원 ID 앞의 0, 부호, 공백은 허용하지 않는다.")
				.schema(new StringSchema().pattern(ACTOR_PATTERN)));
		addError(responses, "400", "`INVALID_EXPECTED_ACTOR` 기대 계정 헤더 누락, 중복 또는 값 형식 오류");
		addError(responses, "409", "`ACCOUNT_CHANGED` 기대 계정과 실제 인증 주체가 다름. 컨트롤러 실행 전 거부");
		responses.forEach((code, response) -> {
			if (code.startsWith("2")) {
				response.addHeaderObject(ActorBinding.ACTUAL_ACTOR, new Header().required(true)
						.description("서버가 인증에서 확인한 회원 ID 또는 비로그인 `guest`.")
						.schema(new StringSchema().pattern(ACTOR_PATTERN)));
				response.addHeaderObject(HttpHeaders.CACHE_CONTROL, new Header().required(true)
						.description("응답을 캐시하지 않는다.").schema(new StringSchema().example("no-store")));
			}
		});
	}

	private static void addError(ApiResponses responses, String code, String description) {
		ApiResponse existing = responses.get(code);
		if (existing == null) {
			responses.addApiResponse(code, new ApiResponse().description(description));
		}
		else {
			existing.setDescription(existing.getDescription() + "\n\n" + description);
		}
	}

	/** 로그인과 로그아웃은 Spring Security 필터가 처리하므로 컨트롤러가 없다. 명세에 직접 넣는다. */
	private static void addLoginAndLogout(OpenAPI openApi) {
		Schema<?> form = new ObjectSchema().addProperty("email", new StringSchema().example("kim@example.com"))
				.addProperty("password", new StringSchema().format("password").example("password1234"))
				.required(List.of("email", "password"));
		Operation login = new Operation().addTagsItem(AUTH_TAG).operationId("login").summary("로그인")
				.description("""
						본문은 `application/x-www-form-urlencoded`만 받는다. JSON 본문은 415, 쿼리 문자열이 있으면 400이다.
						실패 원인(이메일 없음, 비밀번호 불일치 등)은 구분하지 않는다. 로그인하면 세션 ID와 CSRF 토큰이 바뀌므로
						`GET /api/auth/csrf`로 토큰을 다시 받는다.""")
				.requestBody(new RequestBody().required(true).content(new Content()
						.addMediaType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED_VALUE,
								new MediaType().schema(form))))
				.responses(new ApiResponses()
						.addApiResponse("200", new ApiResponse().description("로그인 성공")
								.content(json(new ObjectSchema().addProperty("memberId", new IntegerSchema().format("int64")
										.example(1))
										.required(List.of("memberId")))))
						.addApiResponse("400", new ApiResponse().description("`INVALID_INPUT` 로그인 URL에 쿼리 문자열이 있음"))
						.addApiResponse("401", new ApiResponse().description("`LOGIN_FAILED` 이메일 또는 비밀번호가 맞지 않음"))
						.addApiResponse("415", new ApiResponse().description("`UNSUPPORTED_MEDIA_TYPE` 폼 본문이 아님"))
						.addApiResponse("429", new ApiResponse()
								.description("`TOO_MANY_LOGIN_ATTEMPTS` 로그인 실패 제한. `Retry-After`(초) 뒤에 다시 시도한다")
								.addHeaderObject("Retry-After", new Header().schema(new IntegerSchema()))));
		Operation logout = new Operation().addTagsItem(AUTH_TAG).operationId("logout").summary("로그아웃")
				.description("세션을 무효화하고 `JSESSIONID` 쿠키를 지운다. 로그인하지 않은 상태에서도 204다. 이후 변경 요청에는 새 CSRF 토큰이 필요하다.")
				.responses(new ApiResponses().addApiResponse("204", new ApiResponse().description("로그아웃 성공")));
		openApi.path("/api/auth/login", new PathItem().post(login));
		openApi.path("/api/auth/logout", new PathItem().post(logout));
	}

	private static Content json(Schema<?> schema) {
		return new Content().addMediaType(org.springframework.http.MediaType.APPLICATION_JSON_VALUE,
				new MediaType().schema(schema));
	}

	private static Tag tag(String name, String description) {
		return new Tag().name(name).description(description);
	}

	private static Object parse(String json) {
		try {
			return Json.mapper().readValue(json, Object.class);
		}
		catch (Exception exception) {
			throw new IllegalStateException("요청 예시가 JSON이 아니다: " + json, exception);
		}
	}

	private static Map<Class<?>, String> requestExamples() {
		Map<Class<?>, String> examples = new LinkedHashMap<>();
		examples.put(SignupRequest.class, """
				{"email": "kim@example.com", "password": "password1234", "nickname": "kim"}""");
		examples.put(NicknameChangeRequest.class, """
				{"nickname": "김미리"}""");
		// ID는 개발용 샘플 데이터(sql/sample-cafe-menu.sql) 기준이다. 마감 시각은 현재부터 24시간 이내여야 하므로 보내기 전에 바꾼다.
		examples.put(RecruitmentRequest.class, """
				{"title": "세미나 끝나고 커피 사러 가요", "cafeId": 900001, "pickupPlace": "AI공학관 2층 세미나실 앞",
				 "deadlineAt": "2026-12-01T14:20:00+09:00", "expectedReturnAt": "2026-12-01T14:50:00+09:00", "maxQuantity": 6}""");
		examples.put(CancelRequest.class, """
				{"reason": "카페가 임시 휴무예요"}""");
		examples.put(NoticeRequest.class, """
				{"body": "10분 정도 늦어요. 2층 로비로 와 주세요."}""");
		examples.put(ExpectedReturnRequest.class, """
				{"expectedReturnAt": "2026-12-01T15:10:00+09:00"}""");
		examples.put(OrderRequest.class, """
				{"items": [{"menuId": 902001, "optionIds": [904001, 904003], "quantity": 2}]}""");
		examples.put(PurchaseItemsRequest.class, """
				{"items": [{"orderItemId": 31, "actualQuantity": 1, "shortageReason": "ICE 품절"}]}""");
		examples.put(ApplyAllRequest.class, """
				{"overwrite": false}""");
		examples.put(PurchaseAmountsRequest.class, """
				{"amounts": [{"participationId": 12, "requestedAmount": 4500}]}""");
		return Map.copyOf(examples);
	}

}
