package com.miri.backend.recruitment.controller;

import java.net.URI;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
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

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * 담당자는 요청 본문이 아니라 세션의 MemberPrincipal로 판단한다.
 */
@Tag(name = "모집")
@RestController
@RequestMapping("/api/recruitments")
@RequiredArgsConstructor
public class RecruitmentController {

	private final RecruitmentService recruitmentService;

	@Operation(summary = "모집글 작성", description = "작성자가 담당자(HOST)가 된다. 마감 시각은 현재부터 24시간 이내, 예상 복귀 시각은 마감 이후 24시간 이내다. `Location` 헤더에 상세 경로를 준다.")
	@ApiResponse(responseCode = "201", description = "작성한 모집글 상세", headers = @Header(name = HttpHeaders.LOCATION,
			description = "작성한 모집글의 상세 경로", required = true, schema = @Schema(type = "string", format = "uri-reference")))
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_RECRUITMENT_TITLE`, `INVALID_PICKUP_PLACE`, `INVALID_EXPECTED_RETURN`, `INVALID_MAX_QUANTITY`, `INVALID_DEADLINE`, `INVALID_CAFE` (이 순서로 첫 오류만)")
	@PostMapping
	public ResponseEntity<RecruitmentResponse> create(@AuthenticationPrincipal MemberPrincipal principal,
			@Valid @RequestBody RecruitmentRequest request) {
		RecruitmentResponse response = recruitmentService.create(principal.memberId(), request);
		return ResponseEntity.created(URI.create("/api/recruitments/" + response.recruitmentId())).body(response);
	}

	@Operation(summary = "모집글 목록", description = "비로그인 가능. `scope=open`(기본값)은 판매 중인 카페의 모집 중인 글, `ongoing`은 마감 후 진행 중(CLOSED, PURCHASING, PURCHASE_CONFIRMED)인 글이다. 마감 임박 순이다. 전체 개수 대신 `hasNext`를 준다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 잘못된 `scope`, `page`(0 이상), `size`(1~50)")
	@GetMapping
	public RecruitmentListResponse list(
			@Parameter(schema = @Schema(allowableValues = { "open", "ongoing" }, defaultValue = "open")) @RequestParam(defaultValue = "open") String scope,
			@RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
		return recruitmentService.list(scope, page, size);
	}

	@Operation(summary = "모집글 상세", description = "비로그인 가능. `status`는 현재 시각 기준의 논리 상태다. `viewerRole`은 GUEST, MEMBER, PARTICIPANT, HOST 중 하나이고, `notice`는 HOST와 PARTICIPANT에게만 값이 있다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	// 비로그인 사용자는 principal이 null이다.
	@GetMapping("/{recruitmentId}")
	public RecruitmentResponse get(@PathVariable Long recruitmentId,
			@AuthenticationPrincipal @Nullable MemberPrincipal principal) {
		return recruitmentService.get(recruitmentId, principal == null ? null : principal.memberId());
	}

	@Operation(summary = "모집글 수정", description = "담당자만, OPEN에서만. 다른 참여자가 있으면 픽업 장소 변경과 마감 단축을 할 수 없고, 주문이 있으면 카페를 바꿀 수 없다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_RECRUITMENT_TITLE`, `INVALID_PICKUP_PLACE`, `INVALID_EXPECTED_RETURN`, `INVALID_MAX_QUANTITY`, `INVALID_DEADLINE`, `INVALID_CAFE` (이 순서로 첫 오류만)")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_NOT_OPEN`, `CAFE_CANNOT_BE_CHANGED`, `RECRUITMENT_HAS_PARTICIPANTS`, `DEADLINE_CANNOT_BE_SHORTENED`, `MAX_QUANTITY_BELOW_ORDERED`")
	@PutMapping("/{recruitmentId}")
	public RecruitmentResponse update(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody RecruitmentRequest request) {
		return recruitmentService.update(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "수동 마감", description = "담당자만, OPEN에서만. 마감 시각 전에 모집을 마감한다. 본문은 없다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_NOT_OPEN` 모집 중이 아님")
	@PostMapping("/{recruitmentId}/close")
	public RecruitmentResponse close(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId) {
		return recruitmentService.close(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "모집 취소", description = "담당자만. OPEN, CLOSED, PURCHASING에서 사유(1~200자, 줄바꿈 허용)를 입력해 취소한다. PURCHASING에서는 기록된 실제 구매가 없어야 하고 `confirmNoPurchase: true`를 함께 보낸다. 결제 필수 모집은 결제 완료 참여자의 남은 금액을 테스트 결제에서 전액 환불한다(환불 결과와 관계없이 취소는 유지).")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_CANCEL_REASON`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_CANNOT_BE_CANCELLED`, `PURCHASE_RECORDED`, `NO_PURCHASE_NOT_CONFIRMED`. 결제 필수 모집: `PAYMENT_CONFIRMATION_IN_PROGRESS`(message에 확인 중 인원 수)")
	@ApiResponse(responseCode = "503", description = "`PAYMENT_PROVIDER_UNAVAILABLE` 결제 필수 모집에서 결제 공급자 설정 불일치(상태 변경 없음)")
	@PostMapping("/{recruitmentId}/cancel")
	public RecruitmentResponse cancel(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody CancelRequest request) {
		return recruitmentService.cancel(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "담당자 공지 교체", description = "담당자만, OPEN~PURCHASE_CONFIRMED. 현재 공지를 새 내용으로 바꾼다(삭제 없음). 앞뒤 공백을 제거한 뒤 1~500자이며 줄바꿈(LF)만 허용한다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`(`body`가 문자열이 아님), `INVALID_NOTICE`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_ENDED` 완료 또는 취소된 모집")
	@PutMapping("/{recruitmentId}/notice")
	public RecruitmentResponse updateNotice(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody NoticeRequest request) {
		return recruitmentService.updateNotice(principal.memberId(), recruitmentId, request);
	}

	@Operation(summary = "예상 복귀 시각 변경", description = "담당자만, OPEN~PURCHASE_CONFIRMED. 마감 전은 `마감 < 복귀 ≤ 마감 + 24시간`, 마감 후는 `현재 < 복귀 ≤ 실제 마감 + 24시간`이다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT`, `INVALID_EXPECTED_RETURN`")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECRUITMENT_ENDED` 완료 또는 취소된 모집")
	@PatchMapping("/{recruitmentId}/expected-return")
	public RecruitmentResponse changeExpectedReturn(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable Long recruitmentId, @Valid @RequestBody ExpectedReturnRequest request) {
		return recruitmentService.changeExpectedReturn(principal.memberId(), recruitmentId, request);
	}

}
