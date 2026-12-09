package com.miri.backend.contribution.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.contribution.dto.ContributionPointResponse;
import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.security.MemberPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "기여 포인트")
@RestController
@RequestMapping("/api/members/me/contribution-points")
@RequiredArgsConstructor
public class ContributionPointController {

	private final ContributionPointService contributionPointService;

	@Operation(summary = "내 기여 포인트 조회", description = "로그인한 회원 본인의 사용 가능 포인트와 예약 중 포인트다. 결제 필수 모집에 새로 참여하면 1P가 예약되고, 7일이 지난 미종결 예약은 별도 처리 없이 사용 가능 포인트로 계산한다. 포인트 기록이 없으면 최초 지급 5P를 보여 준다. 조회는 포인트 데이터를 바꾸지 않는다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@GetMapping
	public ContributionPointResponse getMine(@AuthenticationPrincipal MemberPrincipal principal) {
		return contributionPointService.getMine(principal.memberId());
	}

}
