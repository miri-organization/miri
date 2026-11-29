package com.miri.backend.global.security;

import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "인증")
@RestController
public class CsrfController {

	@Operation(summary = "CSRF 토큰 발급", description = "변경 요청(POST, PUT, PATCH, DELETE)의 `X-CSRF-TOKEN` 헤더에 넣을 토큰이다. 세션에 저장되므로 로그인·로그아웃 뒤에는 다시 받는다. Swagger UI에서는 Authorize의 `csrf`에 넣는다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@GetMapping("/api/auth/csrf")
	public CsrfTokenResponse csrf(CsrfToken csrfToken) {
		return new CsrfTokenResponse(csrfToken.getHeaderName(), csrfToken.getToken());
	}

	public record CsrfTokenResponse(String headerName, String token) {
	}

}
