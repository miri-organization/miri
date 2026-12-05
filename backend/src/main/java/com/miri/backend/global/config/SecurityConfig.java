package com.miri.backend.global.config;

import java.util.Map;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.DelegatingPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import com.miri.backend.global.security.JsonAccessDeniedHandler;
import com.miri.backend.global.security.JsonAuthenticationEntryPoint;
import com.miri.backend.global.security.JsonLoginFailureHandler;
import com.miri.backend.global.security.JsonLoginSuccessHandler;
import com.miri.backend.global.security.LoginRequestDetails;
import com.miri.backend.global.security.LoginRequestFormatFilter;

import jakarta.servlet.DispatcherType;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	private static final String LOGIN_URL = "/api/auth/login";

	private static final String EMAIL_PARAMETER = "email";

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, JsonMapper jsonMapper) throws Exception {
		return http
				.authorizeHttpRequests(authorize -> authorize
						// 서버 내부의 오류 처리만 허용한다. /error를 직접 요청하면 아래 규칙에서 거부된다.
						.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
						.requestMatchers(HttpMethod.GET, "/api/auth/csrf").permitAll()
						// 카페·메뉴 카탈로그 조회는 비로그인 사용자에게도 공개한다.
						.requestMatchers(HttpMethod.GET, "/api/cafes", "/api/cafes/*/menus", "/api/menus/*").permitAll()
						// 모집 목록과 상세는 비로그인 사용자에게도 공개한다. 작성·수정·마감·취소는 아래 규칙으로 인증한다.
						.requestMatchers(HttpMethod.GET, "/api/recruitments", "/api/recruitments/*").permitAll()
						// 회원가입은 비회원에게만 허용한다.
						.requestMatchers(HttpMethod.POST, "/api/auth/signup").anonymous()
						.requestMatchers("/api/**").hasRole("USER")
						.anyRequest().denyAll())
				.csrf(csrf -> csrf.csrfTokenRepository(new HttpSessionCsrfTokenRepository()))
				.exceptionHandling(exception -> exception
						.authenticationEntryPoint(new JsonAuthenticationEntryPoint(jsonMapper))
						.accessDeniedHandler(new JsonAccessDeniedHandler(jsonMapper)))
				.httpBasic(AbstractHttpConfigurer::disable)
				// CSRF 검증 뒤, 인증하기 전에 잘못된 형식의 로그인 요청을 거부한다.
				.addFilterBefore(new LoginRequestFormatFilter(LOGIN_URL, jsonMapper),
						UsernamePasswordAuthenticationFilter.class)
				.formLogin(form -> form
						.loginProcessingUrl(LOGIN_URL)
						.usernameParameter(EMAIL_PARAMETER)
						.passwordParameter("password")
						// 로그인 실패 제한과 이메일 검증에만 사용하며 인증 결과에는 남기지 않는다.
						.authenticationDetailsSource(request -> new LoginRequestDetails(request.getRemoteAddr(),
								request.getParameter(EMAIL_PARAMETER)))
						.successHandler(new JsonLoginSuccessHandler(jsonMapper))
						.failureHandler(new JsonLoginFailureHandler(jsonMapper)))
				.logout(logout -> logout
						.logoutUrl("/api/auth/logout")
						// 같은 세션의 요청들은 세션에 저장된 SecurityContext 객체 하나를 함께 쓴다. 로그아웃이 그 객체의
						// 인증을 지우면 이미 인증·계정 검사를 통과한 다른 요청의 인증 주체가 처리 도중 사라진다.
						// 세션 무효화와 이 요청의 SecurityContextHolder 정리는 그대로 하므로 이후 요청은 인증되지 않는다.
						// 회원 정책 11장 참고.
						.clearAuthentication(false)
						.deleteCookies("JSESSIONID")
						.logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
				// 로그인 후 원래 요청으로 이동하지 않으므로, 거부된 요청을 저장하느라 세션을 만들지 않는다.
				.requestCache(AbstractHttpConfigurer::disable)
				.build();
	}

	@Bean
	PasswordEncoder passwordEncoder() {
		return new DelegatingPasswordEncoder("bcrypt", Map.of("bcrypt", new BCryptPasswordEncoder()));
	}

}
