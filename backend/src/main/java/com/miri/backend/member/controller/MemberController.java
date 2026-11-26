package com.miri.backend.member.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.member.dto.MemberResponse;
import com.miri.backend.member.dto.NicknameChangeRequest;
import com.miri.backend.member.service.MemberService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/members/me")
@RequiredArgsConstructor
public class MemberController {

	private final MemberService memberService;

	@GetMapping
	public MemberResponse getMe(@AuthenticationPrincipal MemberPrincipal principal) {
		return MemberResponse.from(memberService.getMember(principal.memberId()));
	}

	@PatchMapping("/nickname")
	public MemberResponse changeNickname(@AuthenticationPrincipal MemberPrincipal principal,
			@Valid @RequestBody NicknameChangeRequest request) {
		return MemberResponse.from(memberService.changeNickname(principal.memberId(), request.nickname()));
	}

}
