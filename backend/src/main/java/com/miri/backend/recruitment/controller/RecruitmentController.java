package com.miri.backend.recruitment.controller;

import java.net.URI;

import org.jspecify.annotations.Nullable;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.ExpectedReturnRequest;
import com.miri.backend.recruitment.dto.NoticeRequest;
import com.miri.backend.recruitment.dto.RecruitmentListResponse;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.dto.RecruitmentResponse;
import com.miri.backend.recruitment.service.RecruitmentService;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 담당자는 요청 본문이 아니라 세션의 MemberPrincipal로 판단한다.
 */
@RestController
@RequestMapping("/api/recruitments")
@RequiredArgsConstructor
public class RecruitmentController {

	private final RecruitmentService recruitmentService;

	@PostMapping
	public ResponseEntity<RecruitmentResponse> create(@AuthenticationPrincipal MemberPrincipal principal,
			@Valid @RequestBody RecruitmentRequest request) {
		RecruitmentResponse response = recruitmentService.create(principal.memberId(), request);
		return ResponseEntity.created(URI.create("/api/recruitments/" + response.recruitmentId())).body(response);
	}

	@GetMapping
	public RecruitmentListResponse list(@RequestParam(defaultValue = "open") String scope,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return recruitmentService.list(scope, page, size);
	}

	// 비로그인 사용자는 principal이 null이다.
	@GetMapping("/{recruitmentId}")
	public RecruitmentResponse get(@PathVariable Long recruitmentId,
			@AuthenticationPrincipal @Nullable MemberPrincipal principal) {
		return recruitmentService.get(recruitmentId, principal == null ? null : principal.memberId());
	}

	@PutMapping("/{recruitmentId}")
	public RecruitmentResponse update(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody RecruitmentRequest request) {
		return recruitmentService.update(principal.memberId(), recruitmentId, request);
	}

	@PostMapping("/{recruitmentId}/close")
	public RecruitmentResponse close(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return recruitmentService.close(principal.memberId(), recruitmentId);
	}

	@PostMapping("/{recruitmentId}/cancel")
	public RecruitmentResponse cancel(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody CancelRequest request) {
		return recruitmentService.cancel(principal.memberId(), recruitmentId, request);
	}

	@PutMapping("/{recruitmentId}/notice")
	public RecruitmentResponse updateNotice(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody NoticeRequest request) {
		return recruitmentService.updateNotice(principal.memberId(), recruitmentId, request);
	}

	@PatchMapping("/{recruitmentId}/expected-return")
	public RecruitmentResponse changeExpectedReturn(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody ExpectedReturnRequest request) {
		return recruitmentService.changeExpectedReturn(principal.memberId(), recruitmentId, request);
	}

}
