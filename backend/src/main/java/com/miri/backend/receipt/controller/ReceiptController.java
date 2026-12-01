package com.miri.backend.receipt.controller;

import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.dto.ReceiptResponse;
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
