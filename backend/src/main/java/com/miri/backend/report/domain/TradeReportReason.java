package com.miri.backend.report.domain;

import java.util.Arrays;

import org.jspecify.annotations.Nullable;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

/** 일반 거래 신고 사유(설계 §6). 알 수 없는 값은 400 {@code INVALID_INPUT}이다. */
public enum TradeReportReason {

	/** 노쇼. */
	NO_SHOW,

	/** 주문·구매 내역 불일치. */
	ORDER_MISMATCH,

	/** 부적절한 행동. */
	INAPPROPRIATE_CONDUCT,

	/** 기타. */
	OTHER;

	public static TradeReportReason parse(@Nullable String value) {
		return Arrays.stream(values()).filter(reason -> reason.name().equals(value)).findFirst()
				.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT));
	}

}
