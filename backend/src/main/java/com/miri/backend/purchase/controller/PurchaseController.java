package com.miri.backend.purchase.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.dto.PurchaseSheetResponse;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.dto.RecruitmentResponse;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 담당자의 구매 진행(구매 정책). 담당자는 세션의 MemberPrincipal로 판단한다. 모두 로그인이 필요하다.
 * 부분 수정은 PATCH(보완 3), 상태 전이와 일괄 반영은 행위별 POST다(모집 정책 12장).
 * 픽업 완료는 모집의 종료 행위라 구매 하위 경로가 아닌 {@code /complete}다(보완 2).
 */
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}")
@RequiredArgsConstructor
public class PurchaseController {

	private final PurchaseService purchaseService;

	@PostMapping("/purchase/start")
	public RecruitmentResponse start(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.start(principal.memberId(), recruitmentId);
	}

	@GetMapping("/purchase")
	public PurchaseSheetResponse getSheet(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.getSheet(principal.memberId(), recruitmentId);
	}

	@PatchMapping("/purchase/items")
	public PurchaseSheetResponse recordItems(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody PurchaseItemsRequest request) {
		return purchaseService.recordItems(principal.memberId(), recruitmentId, request);
	}

	@PostMapping("/purchase/apply-all")
	public PurchaseSheetResponse applyAll(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody ApplyAllRequest request) {
		return purchaseService.applyAll(principal.memberId(), recruitmentId, request);
	}

	@PatchMapping("/purchase/amounts")
	public PurchaseSheetResponse saveAmounts(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody PurchaseAmountsRequest request) {
		return purchaseService.saveAmounts(principal.memberId(), recruitmentId, request);
	}

	@PostMapping("/purchase/confirm")
	public PurchaseSheetResponse confirm(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.confirm(principal.memberId(), recruitmentId);
	}

	@PostMapping("/complete")
	public PurchaseSheetResponse complete(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.complete(principal.memberId(), recruitmentId);
	}

}
