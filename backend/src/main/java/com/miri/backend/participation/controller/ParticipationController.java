package com.miri.backend.participation.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.participation.dto.HostOrdersResponse;
import com.miri.backend.participation.dto.MyOrderResponse;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationQueryService;
import com.miri.backend.participation.service.ParticipationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 내 주문은 세션의 회원으로 찾는다. 담당자 본인 주문도 같은 API를 쓴다. 모두 로그인이 필요하다.
 */
@Tag(name = "참여·주문")
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}")
@RequiredArgsConstructor
public class ParticipationController {

	private final ParticipationService participationService;

	private final ParticipationQueryService participationQueryService;

	@Operation(summary = "내 주문 전체 교체(참여)", description = "OPEN에서만. 처음이면 참여하고, 이미 참여했으면 보낸 내용으로 내 주문 전체를 바꾼다. 가격은 서버가 계산한다. 같은 메뉴·옵션 조합은 한 줄로 보낸다. 담당자도 본인 주문을 넣을 수 있다. 결제 필수 모집에 담당자가 아닌 회원이 새로 참여하면 기여 포인트 1P를 예약한다(기존 주문 수정은 예약하지 않는다).")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_ORDER_ITEMS`, `INVALID_MENU_OPTION`, `INVALID_MENU`, `INVALID_OPTION_SELECTION`, `ORDER_PRICE_OUT_OF_RANGE`")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_NOT_OPEN`, `CAFE_NOT_ORDERABLE`, `ORDER_QUANTITY_EXCEEDED`, `INSUFFICIENT_CONTRIBUTION_POINTS` 결제 필수 모집에 새로 참여할 기여 포인트가 없음")
	@PutMapping("/participations/me")
	public MyOrderResponse replaceMyOrder(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody OrderRequest request) {
		return participationService.replaceMyOrder(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "참여 철회", description = "OPEN에서만. 내 참여와 주문 품목을 지운다. 이 참여에 예약된 기여 포인트는 돌려준다.")
	@ApiResponse(responseCode = "204", description = "철회 성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_NOT_OPEN` 모집 중이 아님")
	@DeleteMapping("/participations/me")
	public ResponseEntity<Void> withdraw(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		participationService.withdraw(principal.memberId(), recruitmentId);
		return ResponseEntity.noContent().build();
	}

	@Operation(summary = "내 주문 조회", description = "참여한 회원(담당자 본인 주문 포함). 모든 상태에서 볼 수 있다. 구매 확정 이후에는 본인의 구매 결과와 요청 금액(`purchase`)이 들어 있다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `PARTICIPATION_NOT_FOUND`(참여하지 않음, 철회함, 본인 주문이 없는 담당자)")
	@GetMapping("/participations/me")
	public MyOrderResponse getMyOrder(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return participationQueryService.getMyOrder(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "담당자 주문 취합", description = "담당자만. 참여자별 주문과 메뉴·옵션 조합별 합계를 준다. 참여자는 닉네임으로만 표시한다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@GetMapping("/orders")
	public HostOrdersResponse getHostOrders(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return participationQueryService.getHostOrders(principal.memberId(), recruitmentId);
	}

}
