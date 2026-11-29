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

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@Tag(name = "회원")
@RestController
@RequestMapping("/api/members/me")
@RequiredArgsConstructor
public class MemberController {

	private final MemberService memberService;

	@Operation(summary = "내 정보 조회", description = "로그인한 회원의 정보다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@GetMapping
	public MemberResponse getMe(@AuthenticationPrincipal MemberPrincipal principal) {
		return MemberResponse.from(memberService.getMember(principal.memberId()));
	}

	@Operation(summary = "닉네임 변경", description = "닉네임은 2~20자의 한글, 영문, 숫자다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_NICKNAME`")
	@ApiResponse(responseCode = "409", description = "`DUPLICATE_NICKNAME`")
	@PatchMapping("/nickname")
	public MemberResponse changeNickname(@AuthenticationPrincipal MemberPrincipal principal,
			@Valid @RequestBody NicknameChangeRequest request) {
		return MemberResponse.from(memberService.changeNickname(principal.memberId(), request.nickname()));
	}

}
