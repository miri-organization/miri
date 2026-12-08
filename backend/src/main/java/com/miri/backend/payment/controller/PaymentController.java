package com.miri.backend.payment.controller;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.payment.dto.ConfirmPaymentRequest;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentStatusResponse;
import com.miri.backend.payment.dto.PaymentSyncResponse;
import com.miri.backend.payment.dto.PreparePaymentResponse;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.payment.service.PaymentService.ConfirmOutcome;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 결제 필수 모집의 테스트 결제(결제 정책 8장 A1·A2·A4·A10). 토스페이먼츠 테스트 환경이며 실제 돈이 이동하지 않는다.
 * 모두 로그인과 계정 일치 헤더가 필요하다({@code /api/recruitments/**}).
 */
@Tag(name = "결제")
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}/payments")
@RequiredArgsConstructor
public class PaymentController {

	private final PaymentService paymentService;

	@Operation(summary = "결제 준비", description = "비담당 참여자만. OPEN·CLOSED(구매 시작 전)에서 서버가 주문 스냅샷으로 계산한 금액(100~1,000,000원)으로 결제 시도를 만든다. 반환한 orderId·amount로 토스 테스트 결제창(카드)을 연다.")
	@ApiResponse(responseCode = "201", description = "결제 시도 생성")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PAYMENT_NOT_REQUIRED`, `PAYMENT_NOT_OPEN`, `HOST_PAYMENT_NOT_ALLOWED`, `PAYMENT_IN_PROGRESS`, `PAYMENT_ALREADY_COMPLETED`, `PAYMENT_AMOUNT_OUT_OF_RANGE`")
	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	public PreparePaymentResponse prepare(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.prepare(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "결제 승인", description = "결제창 복귀 쿼리의 paymentKey·amount로 승인한다. amount는 서버 저장 금액과 비교만 한다. 결과가 확정되지 않으면(타임아웃·응답 유실) 202이며 재동기화나 같은 요청으로 확정한다. 이미 결제 완료면 200으로 현재 상태를 돌려준다.")
	@ApiResponse(responseCode = "200", description = "결제 완료")
	@ApiResponse(responseCode = "202", description = "결과 미확정(결제 확인 중)")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PAYMENT_NOT_FOUND` 이 모집의 내 결제 시도가 아님")
	@ApiResponse(responseCode = "409", description = "`PAYMENT_AMOUNT_MISMATCH`, `PAYMENT_EXPIRED`, `PAYMENT_NOT_OPEN`, `PAYMENT_ORDER_CHANGED`, `PAYMENT_IN_PROGRESS`, `PAYMENT_ALREADY_COMPLETED`, `PAYMENT_FAILED`, `PAYMENT_REJECTED`")
	@PostMapping("/{orderId}/confirm")
	public ResponseEntity<MyPaymentResponse> confirm(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @PathVariable String orderId,
			@Valid @RequestBody ConfirmPaymentRequest request) {
		ConfirmOutcome outcome = paymentService.confirm(principal.memberId(), recruitmentId, orderId,
				request.paymentKey(), request.amount());
		return ResponseEntity.status(outcome.pending() ? HttpStatus.ACCEPTED : HttpStatus.OK).body(outcome.payment());
	}

	@Operation(summary = "내 결제 상태", description = "참여자 본인의 결제·환불 상태. 외부 결제 서비스를 호출하지 않는다. 담당자와 결제 필수가 아닌 모집은 NOT_REQUIRED다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`")
	@GetMapping("/me")
	public MyPaymentResponse getMine(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.getMine(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "결제 취소", description = "비담당 참여자만. 구매 시작 전(OPEN·CLOSED)에 결제를 취소하고 남은 금액 전체를 환불받는다(테스트 결제). 응답은 내 결제 상태이며 취소 처리 중(REFUND_PENDING), 실패(refundFailed), 완료(REFUNDED)가 보인다. 취소가 완료로 확인돼야 주문 잠금이 풀린다. 처리 중이면 다시 호출해도 새 취소를 만들지 않는다.")
	@ApiResponse(responseCode = "200", description = "취소 요청 처리(결과는 본문 상태)")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PAYMENT_NOT_REQUIRED`, `PAYMENT_NOT_CANCELLABLE`, `PAYMENT_IN_PROGRESS`")
	@ApiResponse(responseCode = "503", description = "`PAYMENT_PROVIDER_UNAVAILABLE`")
	@PostMapping("/me/cancel")
	public MyPaymentResponse cancelMine(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.cancelMine(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "결제 현황", description = "담당자만. 참여자별 결제·환불·모의 정산 상태와 합계. 구매 대상과 결제 미완료 제외 참여자를 나눈다. 외부 결제 서비스를 호출하지 않는다. 테스트 결제·모의 정산이며 실제 지급은 없다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED`")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PAYMENT_NOT_REQUIRED`")
	@GetMapping
	public PaymentStatusResponse getStatus(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.getStatus(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "결제 상태 재동기화", description = "결과 미확정(결제 확인 중) 승인과 진행 중·미확정 환불을 결제 서비스로 정리한다. 모집이 취소됐으면 다시 생긴 환불 가능 금액도 환불을 요청한다. 담당자는 모집 전체, 참여자는 본인 것만. 화면 진입 시와 사용자의 명시적 요청으로만 호출한다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`")
	@ApiResponse(responseCode = "503", description = "`PAYMENT_PROVIDER_UNAVAILABLE`")
	@PostMapping("/sync")
	public PaymentSyncResponse sync(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return paymentService.sync(principal.memberId(), recruitmentId);
	}

}
