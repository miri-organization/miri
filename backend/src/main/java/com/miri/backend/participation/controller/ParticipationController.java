package com.miri.backend.participation.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.participation.dto.MyOrderResponse;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 내 주문은 세션의 회원으로 찾는다. 담당자 본인 주문도 같은 API를 쓴다.
 */
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}/participations/me")
@RequiredArgsConstructor
public class ParticipationController {

	private final ParticipationService participationService;

	@PutMapping
	public MyOrderResponse replaceMyOrder(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody OrderRequest request) {
		return participationService.replaceMyOrder(principal.memberId(), recruitmentId, request);
	}

	@DeleteMapping
	public ResponseEntity<Void> withdraw(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		participationService.withdraw(principal.memberId(), recruitmentId);
		return ResponseEntity.noContent().build();
	}

}
