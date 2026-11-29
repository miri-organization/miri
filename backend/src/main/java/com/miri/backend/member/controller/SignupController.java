package com.miri.backend.member.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.member.dto.SignupRequest;
import com.miri.backend.member.dto.SignupResponse;
import com.miri.backend.member.service.SignupService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "인증")
@RestController
@RequiredArgsConstructor
public class SignupController {

	private final SignupService signupService;

	@Operation(summary = "회원가입", description = "비로그인 상태에서만 할 수 있다. 가입해도 로그인되지 않으므로 로그인 API를 따로 호출한다. 필수값, 이메일, 비밀번호(8~64자, UTF-8 72바이트 이하), 닉네임 순으로 검사해 첫 오류만 반환한다.")
	@ApiResponse(responseCode = "201", description = "가입 성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_EMAIL`, `INVALID_PASSWORD`, `INVALID_NICKNAME`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 이미 로그인함")
	@ApiResponse(responseCode = "409", description = "`DUPLICATE_EMAIL`, `DUPLICATE_NICKNAME`")
	@ApiResponse(responseCode = "503", description = "`SERVICE_UNAVAILABLE` 재시도 후에도 교착")
	@PostMapping("/api/auth/signup")
	@ResponseStatus(HttpStatus.CREATED)
	public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
		return SignupResponse.from(signupService.signup(request.email(), request.password(), request.nickname()));
	}

}
