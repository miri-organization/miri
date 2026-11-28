package com.miri.backend.activity.controller;

import org.jspecify.annotations.Nullable;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.NumberUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.activity.dto.MyActivityResponse;
import com.miri.backend.activity.service.MyActivityService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.security.MemberPrincipal;

import lombok.RequiredArgsConstructor;

/**
 * 내 활동(ACT). {@code GET /api/recruitments/*}는 비로그인에게 허용되므로 그 아래가 아닌 회원 경로에 둔다(H9).
 * 기본값은 파라미터를 생략했을 때만 쓴다. {@code @RequestParam(defaultValue)}는 {@code ?page=}처럼 빈 값도 생략으로 보고
 * 기본값을 넣으므로, 문자열로 받아 생략(null)과 빈 값을 구분한다. 빈 값과 공백만 있는 값은 400 INVALID_INPUT이다.
 */
@RestController
@RequestMapping("/api/members/me/recruitments")
@RequiredArgsConstructor
public class MyActivityController {

	private final MyActivityService myActivityService;

	@GetMapping
	public MyActivityResponse list(@AuthenticationPrincipal MemberPrincipal principal,
			@RequestParam(required = false) @Nullable String relation,
			@RequestParam(required = false) @Nullable String bucket, @RequestParam(required = false) @Nullable String page,
			@RequestParam(required = false) @Nullable String size) {
		return myActivityService.list(principal.memberId(), valueOrDefault(relation, "joined"),
				valueOrDefault(bucket, "ongoing"), toInt(valueOrDefault(page, "0")), toInt(valueOrDefault(size, "20")));
	}

	private static String valueOrDefault(@Nullable String value, String defaultValue) {
		if (value == null) {
			return defaultValue;
		}
		if (value.isBlank()) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return value;
	}

	/** int 파라미터에 쓰던 Spring 변환과 같은 규칙으로 읽는다. 숫자가 아니거나 int 범위를 넘으면 400이다. */
	private static int toInt(String value) {
		try {
			return NumberUtils.parseNumber(value, Integer.class);
		}
		catch (IllegalArgumentException exception) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
	}

}
