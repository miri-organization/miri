package com.miri.backend.activity.domain;

import java.util.Arrays;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 내 활동의 관계(공지·내 활동 정책 4.2). 담당자 본인 주문은 작성한 모집에만 나온다(H10).
 */
@Getter
@RequiredArgsConstructor
public enum ActivityRelation {

	/** 내가 담당자인 모든 모집. */
	HOSTED("hosted"),
	/** 내 참여 행이 있고 담당자가 내가 아닌 모집. 철회하면 행이 지워지고 취소되어도 남는다. */
	JOINED("joined");

	private final String value;

	public static ActivityRelation from(String value) {
		return Arrays.stream(values()).filter(relation -> relation.value.equals(value)).findFirst()
				.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT));
	}

}
