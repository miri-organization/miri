package com.miri.backend.payment.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PickupIssueRequest;
import com.miri.backend.payment.service.PaymentService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/** 결제 필수 모집의 참여자 수령 확인(A7)과 미수령 신고(A8). 본인 정산 몫만 다룬다. 응답은 내 결제 상태(A4)다. */
@Tag(name = "결제")
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}/participations/me")
@RequiredArgsConstructor
public class PickupController {

	private final PaymentService paymentService;

	@Operation(summary = "수령 확인", description = "결제 필수 모집에서 정산 몫이 있는 참여자 본인만. PURCHASE_CONFIRMED·COMPLETED에서 음료를 받았음을 확인한다. 담당자의 모집 완료와 별개다. 수령 시각은 처음 한 번만 기록하며, 필요한 환불이 완료돼 있으면 모의 정산 완료(RELEASED), 아니면 정산 대기로 남고 환불 완료 때 완료된다. 환불 실패 보류(REFUND_INCOMPLETE)에서도 수령 사실은 기록하고 보류는 유지한다. 미수령 신고 뒤에도 확인할 수 있다. 실제 지급은 없다.")
	@ApiResponse(responseCode = "200", description = "최초 수령 확인")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `SETTLEMENT_NOT_FOUND` 본인 정산 몫 없음(담당자, 결제하지 않은 참여자, 요청 금액 0원)")
	@ApiResponse(responseCode = "409", description = "`SETTLEMENT_NOT_ACTIONABLE` 구매 확정 전이거나 취소된 모집, `PICKUP_ALREADY_CONFIRMED` 이미 수령 확인함(상태 변경 없음)")
	@PostMapping("/pickup-confirmation")
	public MyPaymentResponse confirmPickup(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.confirmPickup(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "미수령 신고", description = "결제 필수 모집에서 정산 몫이 있는 참여자 본인만. 수령 확인 전의 정산 대기에서 받지 못했음을 알리고 그 몫만 정산 보류(NON_RECEIPT)한다. 자동 환불이나 분쟁 처리는 하지 않으며, 나중에 수령을 확인하면 보류가 풀린다.")
	@ApiResponse(responseCode = "200", description = "신고 접수(정산 보류)")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_PICKUP_ISSUE_REASON` 사유 1~100자, 줄바꿈 불가")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `SETTLEMENT_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`SETTLEMENT_NOT_ACTIONABLE` 구매 확정 전, 이미 수령 확인·신고함, 환불 실패 보류 중")
	@PostMapping("/pickup-issue")
	public MyPaymentResponse reportPickupIssue(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody PickupIssueRequest request) {
		return paymentService.reportPickupIssue(principal.memberId(), recruitmentId, request.reason());
	}

}
