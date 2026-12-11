package com.miri.backend.purchase.controller;

import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseConfirmRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.dto.PurchaseSheetResponse;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.receipt.controller.StrictJson;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.recruitment.dto.RecruitmentResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 담당자의 구매 진행(구매 정책). 담당자는 세션의 MemberPrincipal로 판단한다. 모두 로그인이 필요하다.
 * 부분 수정은 PATCH(보완 3), 상태 전이와 일괄 반영은 행위별 POST다(모집 정책 12장).
 * 픽업 완료는 모집의 종료 행위라 구매 하위 경로가 아닌 {@code /complete}다(보완 2).
 */
@Tag(name = "구매")
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}")
@RequiredArgsConstructor
public class PurchaseController {

	private final PurchaseService purchaseService;

	@Operation(summary = "구매 시작", description = "담당자만. CLOSED(수동 또는 시간 마감)이고 담당자 외 참여자가 있어야 한다. PURCHASING으로 바뀐다. 결제 필수 모집은 결제를 마친 참여자만 구매 대상이며, 미결제 참여자의 품목은 실제 수량 0·사유 \"결제 미완료\"로 기록돼 구매 시트의 excludedParticipants로 분리된다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_NOT_CLOSED`, `NO_OTHER_PARTICIPANTS`. 결제 필수 모집: `PAYMENT_CONFIRMATION_IN_PROGRESS`(message에 확인 중 인원 수), `PAYMENT_REFUND_IN_PROGRESS`, `NO_PAID_PARTICIPANTS`(담당자만 있어도 같다)")
	@PostMapping("/purchase/start")
	public RecruitmentResponse start(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.start(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "구매 시트 조회", description = "담당자만. PURCHASING, PURCHASE_CONFIRMED, COMPLETED에서 볼 수 있다. `blockers`는 아직 충족하지 않은 확정 조건이다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS` 구매 시작 전이거나 취소된 모집")
	@GetMapping("/purchase")
	public PurchaseSheetResponse getSheet(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.getSheet(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "실제 구매 수량 기록", description = "담당자만, PURCHASING. 요청에 담은 품목의 실제 구매 수량(0~주문 수량)과 미구매 사유(1~100자, 줄바꿈 불가)를 기록한다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_ACTUAL_QUANTITY`, `INVALID_SHORTAGE_REASON`, `INVALID_PURCHASE_TARGET`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `PARTICIPATION_NOT_PAID` 결제 미완료로 제외된 참여자의 품목")
	@PatchMapping("/purchase/items")
	public PurchaseSheetResponse recordItems(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody PurchaseItemsRequest request) {
		return purchaseService.recordItems(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "정상 구매 일괄 반영", description = "담당자만, PURCHASING. 모든 품목을 주문 수량대로 구매한 것으로 기록한다. 일부 구매나 미구매 기록이 있으면 `overwrite: true`일 때만 덮어쓴다. 확정하지는 않는다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `PURCHASE_EXCEPTIONS_EXIST`")
	@PostMapping("/purchase/apply-all")
	public PurchaseSheetResponse applyAll(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody ApplyAllRequest request) {
		return purchaseService.applyAll(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "요청 금액 저장", description = "담당자만, PURCHASING. 참여자별 요청 금액(0~1,000,000원)을 저장한다. 담당자 본인과 전량 미구매 참여자는 입력하지 않는다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_REQUESTED_AMOUNT`, `INVALID_PURCHASE_TARGET`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `AMOUNT_NOT_EDITABLE`, `REQUESTED_AMOUNT_EXCEEDS_PAID` 결제 필수 모집에서 결제 금액 초과")
	@PatchMapping("/purchase/amounts")
	public PurchaseSheetResponse saveAmounts(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody PurchaseAmountsRequest request) {
		return purchaseService.saveAmounts(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "구매 확정", description = "담당자만, PURCHASING. 모든 품목의 구매 결과, 미구매 사유, 참여자별 요청 금액이 있어야 한다. PURCHASE_CONFIRMED로 바뀐다. 결제 필수 모집은 결제 금액과 요청 금액의 차액을 테스트 결제에서 환불하고 모의 정산 몫을 만든다(부분 취소 불가 결제는 정산 보류). 환불 결과와 관계없이 확정은 유지된다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `ACTUAL_QUANTITY_UNCONFIRMED`, `SHORTAGE_REASON_MISSING`, `NOTHING_PURCHASED`, `REQUESTED_AMOUNT_MISSING`, `AMOUNT_RECHECK_REQUIRED`. AI 활용 확정만 이후 `RECEIPT_REVISION_CONFLICT`, `RECEIPT_ANALYSIS_NOT_EFFECTIVE`, `RECEIPT_ANALYSIS_IN_PROGRESS`, `RECEIPT_EDIT_CONFLICT`, `RECEIPT_REVIEW_REQUIRED`")
	@ApiResponse(responseCode = "503", description = "`PAYMENT_PROVIDER_UNAVAILABLE` 결제 필수 모집에서 결제 공급자 설정 불일치(상태 변경 없음)")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = false, description = "생략하면 기존과 같은 수동 확정입니다. "
			+ "AI 활용 확정은 확인한 최신 유효 분석과 두 버전을 보냅니다.", content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = PurchaseConfirmRequest.class)))
	@PostMapping("/purchase/confirm")
	public PurchaseSheetResponse confirm(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Parameter(hidden = true) @RequestBody(required = false) byte[] body) {
		return purchaseService.confirm(principal.memberId(), recruitmentId, confirmMode(body));
	}

	/** 본문이 없으면 수동 확정이다. {@code {}}, 지원하지 않는 모드, 알 수 없는 필드, 범위 밖 값은 400이다(Task 8-2 계약서 §4). */
	private static PurchaseConfirmRequest confirmMode(byte[] body) {
		if (body == null || body.length == 0) {
			return new PurchaseConfirmRequest.Manual();
		}
		PurchaseConfirmRequest mode = StrictJson.read(body, PurchaseConfirmRequest.class);
		if (mode instanceof PurchaseConfirmRequest.AiAssisted ai && (outOfRange(ai.receiptRevision(), 1)
				|| ai.analysisId() == null || ai.analysisId() < 1 || outOfRange(ai.comparisonVersion(), 0)
				|| outOfRange(ai.editVersion(), 0))) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return mode;
	}

	private static boolean outOfRange(Long value, long min) {
		return value == null || value < min || value > Receipt.MAX_REVISION;
	}

	@Operation(summary = "픽업 완료", description = "담당자만, PURCHASE_CONFIRMED. COMPLETED로 바뀐다. 전달할 음료가 없는 모집도 같은 API로 종료한다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_CONFIRMED` 구매 확정 상태가 아님")
	@PostMapping("/complete")
	public PurchaseSheetResponse complete(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return purchaseService.complete(principal.memberId(), recruitmentId);
	}

}
