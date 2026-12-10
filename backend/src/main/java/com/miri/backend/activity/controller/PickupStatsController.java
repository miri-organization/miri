package com.miri.backend.activity.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.activity.dto.PickupStatsResponse;
import com.miri.backend.activity.service.PickupStatsService;
import com.miri.backend.global.security.MemberPrincipal;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

/**
 * 픽업 실적(Task 10-2). 둘 다 로그인 필요다. 모집 담당자 요약은 {@code GET /api/recruitments/*}의 비로그인 허용 규칙에 걸리지 않는
 * 더 깊은 경로라 SecurityConfig의 회원 전용 규칙을 따른다.
 */
@Tag(name = "픽업 실적")
@RestController
@RequiredArgsConstructor
public class PickupStatsController {

	private static final String COUNT_RULE = "참여자가 수령을 확인(A7)한 양수 정산 몫 한 건을 담당자 제공 1회, 그 참여자 수령 1회로 센 누적 건수다. 미결제·0원·전량 미구매·구매 제외·미응답·미수령 신고만 있는 거래와 담당자의 모집 완료는 세지 않으며, 환불·정산 상태와 무관하다. 두 값이 0이면 확인된 픽업 이력이 없다.";

	private final PickupStatsService pickupStatsService;

	@Operation(summary = "내 픽업 실적", description = "로그인한 회원 본인의 픽업 제공·수령 횟수다. " + COUNT_RULE)
	@ApiResponse(responseCode = "200", description = "성공")
	@GetMapping("/api/members/me/pickup-stats")
	public PickupStatsResponse getMine(@AuthenticationPrincipal MemberPrincipal principal) {
		return pickupStatsService.getMine(principal.memberId());
	}

	@Operation(summary = "모집 담당자 픽업 실적", description = "모집 상세를 보는 로그인 회원에게 그 모집 담당자의 픽업 제공·수령 횟수를 보여 준다. 담당자 식별 정보는 응답에 없다. " + COUNT_RULE)
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@GetMapping("/api/recruitments/{recruitmentId}/pickup-stats/host")
	public PickupStatsResponse getHost(@PathVariable Long recruitmentId) {
		return pickupStatsService.getHost(recruitmentId);
	}

}
