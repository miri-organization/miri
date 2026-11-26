package com.miri.backend.member.controller;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.member.dto.SignupRequest;
import com.miri.backend.member.dto.SignupResponse;
import com.miri.backend.member.service.SignupService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class SignupController {

	private final SignupService signupService;

	@PostMapping("/api/auth/signup")
	@ResponseStatus(HttpStatus.CREATED)
	public SignupResponse signup(@Valid @RequestBody SignupRequest request) {
		return SignupResponse.from(signupService.signup(request.email(), request.password(), request.nickname()));
	}

}
