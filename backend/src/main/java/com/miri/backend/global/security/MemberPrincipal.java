package com.miri.backend.global.security;

import java.io.Serializable;

import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * 로그인 방식과 관계없이 세션에 저장하는 인증 주체. 바뀌지 않는 회원 ID만 가진다.
 */
public record MemberPrincipal(Long memberId) implements AuthenticatedPrincipal, Serializable {

	@Override
	public String getName() {
		return memberId.toString();
	}

}
