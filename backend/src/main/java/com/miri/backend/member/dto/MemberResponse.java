package com.miri.backend.member.dto;

import com.miri.backend.member.domain.Member;

public record MemberResponse(Long memberId, String email, boolean emailVerified, String nickname) {

	public static MemberResponse from(Member member) {
		return new MemberResponse(member.getId(), member.getEmail(), member.isEmailVerified(), member.getNickname());
	}

}
