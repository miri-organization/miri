package com.miri.backend.receipt.controller;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.dto.ReceiptAnalysisAccepted;
import com.miri.backend.receipt.dto.ReceiptAnalysisRequest;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;
import com.miri.backend.receipt.dto.ReceiptLinesRequest;
import com.miri.backend.receipt.dto.ReceiptReviewRequest;
import com.miri.backend.receipt.dto.ReceiptResponse;
import com.miri.backend.receipt.service.ReceiptAnalysisEdits;
import com.miri.backend.receipt.service.ReceiptAnalysisQueries;
import com.miri.backend.receipt.service.ReceiptAnalysisRequests;
import com.miri.backend.receipt.service.ReceiptImageService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;

@Tag(name = "영수증")
@RestController
@RequestMapping("/api/recruitments/{recruitmentId}/receipt")
@RequiredArgsConstructor
public class ReceiptController {

	private static final String IDEMPOTENCY_KEY = "Idempotency-Key";

	private final ReceiptImageService service;

	private final ReceiptAnalysisQueries analysisQueries;

	private final ReceiptAnalysisRequests analysisRequests;

	private final ReceiptAnalysisEdits analysisEdits;

	@Operation(summary = "영수증 이미지 등록 또는 교체", description = "구매 진행 중인 모집의 담당자만 등록할 수 있습니다.",
			parameters = @Parameter(name = IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
					schema = @Schema(type = "string", format = "uuid")))
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
			mediaType = MediaType.MULTIPART_FORM_DATA_VALUE, schema = @Schema(implementation = UploadParts.class)))
	@ApiResponse(responseCode = "201", description = "최초 등록", content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReceiptResponse.Registered.class)))
	@ApiResponse(responseCode = "200", description = "교체", content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReceiptResponse.Registered.class)))
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 잘못된 파트 또는 리비전. `INVALID_RECEIPT_IMAGE` 이미지 검증 실패")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`RECEIPT_REVISION_CONFLICT`, `RECEIPT_IDEMPOTENCY_CONFLICT`, `PURCHASE_NOT_IN_PROGRESS`")
	@ApiResponse(responseCode = "413", description = "`RECEIPT_IMAGE_TOO_LARGE` 파일 또는 요청 크기 초과")
	@ApiResponse(responseCode = "415", description = "`UNSUPPORTED_RECEIPT_IMAGE_TYPE` 지원하지 않는 포맷 또는 본문 타입")
	@ApiResponse(responseCode = "503", description = "`RECEIPT_STORAGE_UNAVAILABLE` 파일 저장 실패. `RECEIPT_IMAGE_PROCESSING_BUSY` 이미지 처리 동시성 한도 초과")
	@PutMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
	public ResponseEntity<ReceiptResponse.Registered> upload(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @Parameter(hidden = true) MultipartHttpServletRequest request) {
		MultipartFile image = onlyImagePart(request);
		long expectedRevision = parseRevision(request.getParameterValues("expectedRevision"), true);
		UUID requestKey = requestKey(Collections.list(request.getHeaders(IDEMPOTENCY_KEY)));
		var registered = service.upload(principal.memberId(), recruitmentId, expectedRevision, requestKey, image);
		if (registered.revision() == 1) {
			return ResponseEntity.created(URI.create("/api/recruitments/" + recruitmentId + "/receipt"))
					.body(registered);
		}
		return ResponseEntity.ok(registered);
	}

	@Operation(summary = "현재 영수증 메타데이터 조회")
	@ApiResponse(responseCode = "200", description = "현재 영수증 정보")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND` 없는 모집글")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS` 영수증 조회가 허용되지 않는 모집 상태")
	@GetMapping
	public ReceiptResponse get(@AuthenticationPrincipal MemberPrincipal principal, @PathVariable long recruitmentId) {
		return service.getReceipt(principal.memberId(), recruitmentId);
	}

	@Operation(summary = "현재 영수증 이미지 조회", parameters = @Parameter(name = "revision",
			in = ParameterIn.QUERY, required = true, schema = @Schema(type = "integer", minimum = "1")))
	@ApiResponse(responseCode = "200", description = "보관 중인 영수증 이미지",
			content = {@Content(mediaType = MediaType.IMAGE_JPEG_VALUE, schema = @Schema(type = "string", format = "binary")),
					@Content(mediaType = MediaType.IMAGE_PNG_VALUE, schema = @Schema(type = "string", format = "binary"))})
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 잘못된 리비전")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `RECEIPT_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`RECEIPT_REVISION_CONFLICT`, `PURCHASE_NOT_IN_PROGRESS`")
	@ApiResponse(responseCode = "410", description = "`RECEIPT_IMAGE_EXPIRED` 이미지 보관 기한 만료")
	@ApiResponse(responseCode = "503", description = "`RECEIPT_STORAGE_UNAVAILABLE` 이미지 파일을 열 수 없음")
	@GetMapping("/image")
	public ResponseEntity<InputStreamResource> image(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @Parameter(hidden = true) HttpServletRequest request) {
		long revision = parseRevision(request.getParameterValues("revision"), false);
		var download = service.open(principal.memberId(), recruitmentId, revision);
		return ResponseEntity.ok()
				.contentType(MediaType.parseMediaType(download.contentType()))
				.contentLength(download.byteSize())
				.header(HttpHeaders.CACHE_CONTROL, "private, no-store")
				.header("X-Content-Type-Options", "nosniff")
				.body(new InputStreamResource(download.stream()));
	}

	@Operation(summary = "영수증 분석 요청", description = "구매 진행 중인 모집의 담당자가 현재 이미지 리비전의 분석을 요청합니다. "
			+ "분석은 비동기로 진행되며 진행 중에는 2초 간격으로 상세를 조회합니다. 같은 리비전을 다시 분석하려면 새 요청 키를 씁니다. "
			+ "분석 결과로 구매가 자동 확정되지 않습니다.",
			parameters = @Parameter(name = IDEMPOTENCY_KEY, in = ParameterIn.HEADER, required = true,
					schema = @Schema(type = "string", format = "uuid")))
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReceiptAnalysisRequest.class)))
	@ApiResponse(responseCode = "202", description = "신규 접수 또는 아직 진행 중인 같은 요청의 재전송")
	@ApiResponse(responseCode = "200", description = "끝난 같은 요청의 재전송")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 요청 키, 본문 형식 또는 리비전 범위 오류")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `RECEIPT_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `RECEIPT_REVISION_CONFLICT`, `RECEIPT_IDEMPOTENCY_CONFLICT` 같은 키의 다른 리비전, `RECEIPT_ANALYSIS_IN_PROGRESS`")
	@ApiResponse(responseCode = "410", description = "`RECEIPT_IMAGE_EXPIRED` 이미지 보관 기한 만료")
	@ApiResponse(responseCode = "429", description = "`RECEIPT_ANALYSIS_LIMIT_REACHED` 모집의 외부 분석 호출 상한")
	@ApiResponse(responseCode = "503", description = "`RECEIPT_ANALYSIS_BUSY` 서비스 전체 대기량 상한 또는 분석기 미설정")
	@PostMapping(value = "/analyses", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ResponseEntity<ReceiptAnalysisAccepted> requestAnalysis(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @Parameter(hidden = true) @RequestBody(required = false) byte[] body,
			@Parameter(hidden = true) HttpServletRequest request) {
		UUID requestKey = requestKey(Collections.list(request.getHeaders(IDEMPOTENCY_KEY)));
		long revision = revision(StrictJson.read(body, ReceiptAnalysisRequest.class).receiptRevision());
		ReceiptAnalysisAccepted accepted = analysisRequests.request(principal.memberId(), recruitmentId, revision,
				requestKey);
		URI location = URI.create("/api/recruitments/" + recruitmentId + "/receipt/analyses/" + accepted.analysisId());
		return ResponseEntity.status(accepted.active() ? HttpStatus.ACCEPTED : HttpStatus.OK).location(location)
				.body(accepted);
	}

	@Operation(summary = "영수증 분석 상세 조회", description = "현재 리비전의 최신 유효 성공본만 최초본과 최신본을 반환합니다. "
			+ "이전 리비전, 대체된 성공본, 진행 중이거나 실패한 시도는 상태만 반환합니다.")
	@ApiResponse(responseCode = "200", description = "분석 상세")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `RECEIPT_ANALYSIS_NOT_FOUND` 없는 분석 또는 다른 모집의 분석")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS` 영수증 조회가 허용되지 않는 모집 상태")
	@ApiResponse(responseCode = "410", description = "`RECEIPT_ANALYSIS_EXPIRED` 분석 상세 보관 기한 만료")
	@GetMapping("/analyses/{analysisId}")
	public ReceiptAnalysisResponse analysis(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @PathVariable long analysisId) {
		return analysisQueries.detail(principal.memberId(), recruitmentId, analysisId);
	}

	@Operation(summary = "영수증 분석 줄 수정", description = "담당자가 최신 유효 분석의 최신본 줄을 정정하고 매칭 방식을 고릅니다. "
			+ "수정과 재비교, 검토 유효성 검사를 한 번에 반영하며 증거가 바뀐 대상의 검토만 해제합니다. 최초본은 바뀌지 않습니다. "
			+ "줄 수정 객체는 모든 필드를 보내며 읽히지 않은 값은 null입니다. 값이 같으면 버전이 그대로입니다.")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReceiptLinesRequest.class)))
	@ApiResponse(responseCode = "200", description = "수정 후 분석 상세")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 형식·중복 줄·범위 오류, `INVALID_RECEIPT_TARGET` 없는 줄, SYSTEM 줄, 고를 수 없는 조합")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `RECEIPT_ANALYSIS_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `RECEIPT_REVISION_CONFLICT`, `RECEIPT_ANALYSIS_NOT_EFFECTIVE`, `RECEIPT_ANALYSIS_IN_PROGRESS`, `RECEIPT_EDIT_CONFLICT`")
	@ApiResponse(responseCode = "410", description = "`RECEIPT_ANALYSIS_EXPIRED` 분석 상세 보관 기한 만료")
	@PatchMapping(value = "/analyses/{analysisId}/lines", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ReceiptAnalysisResponse editLines(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @PathVariable long analysisId,
			@Parameter(hidden = true) @RequestBody(required = false) byte[] body) {
		return analysisEdits.editLines(principal.memberId(), recruitmentId, analysisId,
				StrictJson.read(body, ReceiptLinesRequest.class));
	}

	@Operation(summary = "영수증 분석 검토", description = "담당자가 미연결 줄과 불일치·확인 불가 비교 항목을 검토합니다. "
			+ "메모와 부족분 설명은 대상 1개, 공통 설명은 확인 불가 대상 2개 이상입니다. 부족분 설명은 확정된 부족분을 같은 조합 "
			+ "주문 품목의 실제 구매 수량과 미구매 사유로 정확히 설명할 때만 저장되며 구매 확정 때 다시 확인합니다. "
			+ "resolution이 null이면 검토를 지웁니다. 변경이 있으면 편집 버전만 증가합니다.")
	@io.swagger.v3.oas.annotations.parameters.RequestBody(required = true, content = @Content(
			mediaType = MediaType.APPLICATION_JSON_VALUE, schema = @Schema(implementation = ReceiptReviewRequest.class)))
	@ApiResponse(responseCode = "200", description = "검토 후 분석 상세")
	@ApiResponse(responseCode = "400", description = "`INVALID_INPUT` 형식·중복 대상·대상 개수·메모 길이 오류, `INVALID_RECEIPT_TARGET` 검토할 수 없는 대상이나 부족분 근거 위반")
	@ApiResponse(responseCode = "403", description = "`ACCESS_DENIED` 담당자가 아님")
	@ApiResponse(responseCode = "404", description = "`RECRUITMENT_NOT_FOUND`, `RECEIPT_ANALYSIS_NOT_FOUND`")
	@ApiResponse(responseCode = "409", description = "`PURCHASE_NOT_IN_PROGRESS`, `RECEIPT_REVISION_CONFLICT`, `RECEIPT_ANALYSIS_NOT_EFFECTIVE`, `RECEIPT_ANALYSIS_IN_PROGRESS`, `RECEIPT_EDIT_CONFLICT`")
	@ApiResponse(responseCode = "410", description = "`RECEIPT_ANALYSIS_EXPIRED` 분석 상세 보관 기한 만료")
	@PatchMapping(value = "/analyses/{analysisId}/reviews", consumes = MediaType.APPLICATION_JSON_VALUE)
	public ReceiptAnalysisResponse review(@AuthenticationPrincipal MemberPrincipal principal,
			@PathVariable long recruitmentId, @PathVariable long analysisId,
			@Parameter(hidden = true) @RequestBody(required = false) byte[] body) {
		return analysisEdits.review(principal.memberId(), recruitmentId, analysisId,
				StrictJson.read(body, ReceiptReviewRequest.class));
	}

	private static MultipartFile onlyImagePart(MultipartHttpServletRequest request) {
		if (request.getQueryString() != null || request.getMultiFileMap().size() != 1
				|| request.getFiles("image").size() != 1 || request.getParameterMap().size() != 1
				|| !request.getParameterMap().containsKey("expectedRevision")) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return request.getFile("image");
	}

	private static long parseRevision(String[] values, boolean allowZero) {
		if (values == null || values.length != 1 || !values[0].matches("0|[1-9][0-9]{0,9}")) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		long revision = Long.parseLong(values[0]);
		if (revision > Receipt.MAX_REVISION || (!allowZero && revision == 0)) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return revision;
	}

	private static long revision(Long value) {
		if (value == null || value < 1 || value > Receipt.MAX_REVISION) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		return value;
	}

	private static UUID requestKey(List<String> values) {
		if (values.size() == 1) {
			String value = values.getFirst();
			try {
				UUID key = UUID.fromString(value);
				if (key.toString().equalsIgnoreCase(value)) {
					return key;
				}
			} catch (IllegalArgumentException ignored) {
				// 아래에서 공통 입력 오류로 응답한다.
			}
		}
		throw new BusinessException(ErrorCode.INVALID_INPUT);
	}

	private record UploadParts(
			@Schema(type = "string", format = "binary", requiredMode = Schema.RequiredMode.REQUIRED) MultipartFile image,
			@Schema(example = "0", requiredMode = Schema.RequiredMode.REQUIRED) String expectedRevision) {
	}

}
