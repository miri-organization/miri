package com.miri.backend.global.error;

import org.jspecify.annotations.Nullable;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

	@ExceptionHandler
	public ResponseEntity<ErrorResponse> handleBusinessException(BusinessException exception) {
		ErrorCode errorCode = exception.getErrorCode();
		return ResponseEntity.status(errorCode.getStatus())
				.body(new ErrorResponse(errorCode.name(), exception.getResponseMessage()));
	}

	// 행 잠금 대기 초과와 교착만 503으로 바꾼다. 다른 DB 예외는 아래의 500으로 처리한다.
	@ExceptionHandler
	public ResponseEntity<ErrorResponse> handleLockFailure(PessimisticLockingFailureException exception) {
		log.warn("모집글 행 잠금을 얻지 못했다.", exception);
		return toResponse(ErrorCode.SERVICE_UNAVAILABLE);
	}

	@ExceptionHandler
	public ResponseEntity<ErrorResponse> handleMalformedMultipart(MultipartException exception) {
		return toResponse(ErrorCode.INVALID_INPUT);
	}

	@ExceptionHandler
	public ResponseEntity<ErrorResponse> handleUnexpectedException(Exception exception) {
		log.error("처리하지 못한 예외가 발생했다.", exception);
		return toResponse(ErrorCode.INTERNAL_ERROR);
	}

	// 405, 415 등 Spring MVC 표준 예외는 원래 상태 코드를 유지하고 본문만 공통 형식으로 바꾼다.
	@Override
	protected @Nullable ResponseEntity<Object> handleExceptionInternal(Exception exception, @Nullable Object body,
			HttpHeaders headers, HttpStatusCode statusCode, WebRequest request) {
		if (exception instanceof MaxUploadSizeExceededException) {
			return ResponseEntity.status(statusCode).headers(headers)
					.body(toErrorResponse(ErrorCode.RECEIPT_IMAGE_TOO_LARGE));
		}
		if (exception instanceof HttpMediaTypeNotSupportedException && request instanceof ServletWebRequest servlet
				&& "PUT".equals(servlet.getRequest().getMethod())
				&& servlet.getRequest().getRequestURI().matches(".*/api/recruitments/[^/]+/receipt")) {
			return ResponseEntity.status(statusCode).headers(headers)
					.body(toErrorResponse(ErrorCode.UNSUPPORTED_RECEIPT_IMAGE_TYPE));
		}
		return ResponseEntity.status(statusCode).headers(headers).body(toErrorResponse(statusCode));
	}

	private static ErrorResponse toErrorResponse(HttpStatusCode statusCode) {
		if (statusCode.value() == HttpStatus.BAD_REQUEST.value()) {
			return toErrorResponse(ErrorCode.INVALID_INPUT);
		}
		if (statusCode.is5xxServerError()) {
			return toErrorResponse(ErrorCode.INTERNAL_ERROR);
		}
		return new ErrorResponse(HttpStatus.valueOf(statusCode.value()).name(), "요청을 처리할 수 없습니다.");
	}

	private static ErrorResponse toErrorResponse(ErrorCode errorCode) {
		return new ErrorResponse(errorCode.name(), errorCode.getMessage());
	}

	private static ResponseEntity<ErrorResponse> toResponse(ErrorCode errorCode) {
		return ResponseEntity.status(errorCode.getStatus()).body(toErrorResponse(errorCode));
	}

}
