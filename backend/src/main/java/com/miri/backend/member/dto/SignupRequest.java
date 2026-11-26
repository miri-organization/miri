package com.miri.backend.member.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 필수 입력 여부만 확인한다. 정규화와 세부 규칙은 회원 도메인의 정책에서 검증한다.
 */
public record SignupRequest(
		@NotNull String email,
		@NotNull String password,
		@NotNull String nickname) {

	// record의 기본 구현은 비밀번호 원문을 포함한다.
	@Override
	public String toString() {
		return "SignupRequest[email=" + email + ", nickname=" + nickname + "]";
	}

}
