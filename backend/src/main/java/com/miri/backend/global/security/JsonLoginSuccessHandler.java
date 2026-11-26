package com.miri.backend.global.security;

import java.io.IOException;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import tools.jackson.databind.json.JsonMapper;

@RequiredArgsConstructor
public class JsonLoginSuccessHandler implements AuthenticationSuccessHandler {

	private final JsonMapper jsonMapper;

	@Override
	public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
			Authentication authentication) throws IOException {
		MemberPrincipal principal = (MemberPrincipal) authentication.getPrincipal();
		SecurityResponseWriter.write(response, jsonMapper, HttpStatus.OK, new LoginResponse(principal.memberId()));
	}

	public record LoginResponse(Long memberId) {
	}

}
