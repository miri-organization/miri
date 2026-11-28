package com.miri.backend.activity.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.activity.dto.MyActivityResponse;
import com.miri.backend.activity.service.MyActivityService;
import com.miri.backend.global.security.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/**
 * 내 활동(ACT). {@code GET /api/recruitments/*}는 비로그인에게 허용되므로 그 아래가 아닌 회원 경로에 둔다(H9).
 */
@RestController
@RequestMapping("/api/members/me/recruitments")
@RequiredArgsConstructor
public class MyActivityController {

	private final MyActivityService myActivityService;

	@GetMapping
	public MyActivityResponse list(@AuthenticationPrincipal MemberPrincipal principal,
			@RequestParam(defaultValue = "joined") String relation, @RequestParam(defaultValue = "ongoing") String bucket,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return myActivityService.list(principal.memberId(), relation, bucket, page, size);
	}

}
