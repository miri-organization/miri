package com.miri.backend.global.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springdoc.webmvc.api.OpenApiWebMvcResource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.MemberPrincipal;

import io.swagger.v3.oas.models.OpenAPI;

/**
 * 기본 설정(운영과 같이 local 프로필을 쓰지 않음)에서는 OpenAPI 명세와 Swagger UI가 없고, 문서 경로는 기존 규칙대로 거부된다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class OpenApiDisabledTests {

	@Autowired
	private WebApplicationContext webApplicationContext;

	@Autowired
	private ApplicationContext applicationContext;

	private MockMvc mockMvc;

	@BeforeEach
	void setUp() {
		mockMvc = MockMvcBuilders.webAppContextSetup(webApplicationContext).apply(springSecurity()).build();
	}

	@Test
	void doesNotRegisterDocsBeans() {
		assertThat(applicationContext.getBeanNamesForType(OpenAPI.class)).isEmpty();
		assertThat(applicationContext.getBeanNamesForType(OpenApiConfig.class)).isEmpty();
		assertThat(applicationContext.getBeanNamesForType(OpenApiWebMvcResource.class)).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = { "/v3/api-docs", "/v3/api-docs.yaml", "/v3/api-docs/swagger-config",
			"/swagger-ui.html", "/swagger-ui/index.html" })
	void rejectsDocsPaths(String path) throws Exception {
		mockMvc.perform(get(path)).andExpectAll(status().isUnauthorized(), jsonPath("$.code").value("UNAUTHENTICATED"));
		// 로그인해도 정의되지 않은 경로라 거부된다.
		mockMvc.perform(get(path).with(authentication(UsernamePasswordAuthenticationToken.authenticated(
				new MemberPrincipal(1L), null, AuthorityUtils.createAuthorityList("ROLE_USER")))))
				.andExpectAll(status().isForbidden(), jsonPath("$.code").value("ACCESS_DENIED"));
	}

}
