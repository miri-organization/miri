package com.miri.backend.global.error;

import org.jspecify.annotations.Nullable;

import lombok.Getter;

@Getter
public class BusinessException extends RuntimeException {

	private final ErrorCode errorCode;

	/** 응답 문구를 상황에 맞게 바꿀 때만 있다(예: 확인 중 인원 수). 없으면 {@link ErrorCode}의 기본 문구다. */
	private final @Nullable String detailMessage;

	public BusinessException(ErrorCode errorCode) {
		this(errorCode, (Throwable) null);
	}

	public BusinessException(ErrorCode errorCode, @Nullable Throwable cause) {
		super(errorCode.name(), cause);
		this.errorCode = errorCode;
		this.detailMessage = null;
	}

	/** 오류 코드와 HTTP 상태는 그대로 두고 응답 문구만 바꾼다. */
	public BusinessException(ErrorCode errorCode, String detailMessage) {
		super(errorCode.name());
		this.errorCode = errorCode;
		this.detailMessage = detailMessage;
	}

	/** 응답 본문의 {@code message}. */
	public String getResponseMessage() {
		return detailMessage == null ? errorCode.getMessage() : detailMessage;
	}

}
