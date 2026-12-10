package com.miri.backend.report.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.report.dto.TradeReportRequest;
import com.miri.backend.report.dto.TradeReportResponse;
import com.miri.backend.report.service.TradeReportService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 일반 거래 신고(Task 10-3). 접수만 제공한다. 목록·수정·취소·심사는 없다. 미수령 신고(A8)와 별개다. */
@Tag(name = "거래 신고")
@RestController
@RequiredArgsConstructor
public class TradeReportController {

	private final TradeReportService tradeReportService;

	@Operation(summary = "거래 신고 접수", description = "결제 필수 모집에서 양수 정산 몫이 생긴 거래의 담당자와 참여자가 서로를 신고한다. 참여자는 `participationId` 없이 자기 몫으로 담당자를, 담당자는 결제 현황(A6)의 `participationId`로 그 참여자를 신고한다. 신고자·피신고자 회원 ID는 받지 않는다. 구매 확정(PURCHASE_CONFIRMED)·완료(COMPLETED) 모집에서만, 정산 몫·신고자 방향당 한 번이다. 서로 신고하면 각각 접수된다. 접수는 정산 보류·환불·포인트·픽업 실적을 바꾸지 않는다. 받지 못한 경우는 미수령 신고(A8)를 쓴다.")
	@ApiResponse(responseCode = "201", description = "접수")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 알 수 없는 사유, 설명 규칙(앞뒤 공백 제거 후 1~300자, 줄바꿈·제어 문자 불가), 형식 오류, 담당자의 `participationId` 누락, 참여자의 `participationId` 지정")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글, `TRADE_NOT_FOUND` 신고할 거래 없음(거래 당사자가 아님, 다른 모집이나 담당자 본인의 참여, 미결제·0원·미구매로 정산 몫 없음)")
	@ApiResponse(responseCode = "409", description = "`TRADE_REPORT_NOT_ACTIONABLE` 구매 확정 전이거나 취소된 모집, `TRADE_REPORT_ALREADY_EXISTS` 이미 이 거래를 신고함(신고 내용은 응답하지 않음)")
	@PostMapping("/api/recruitments/{recruitmentId}/trade-reports")
	public ResponseEntity<TradeReportResponse> report(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody TradeReportRequest request) {
		return ResponseEntity.status(HttpStatus.CREATED)
				.body(tradeReportService.report(principal.memberId(), recruitmentId, request));
	}

}
