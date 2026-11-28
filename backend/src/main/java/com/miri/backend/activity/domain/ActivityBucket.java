package com.miri.backend.activity.domain;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;

import org.springframework.data.domain.Sort;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * 내 활동의 진행 구분(H11)과 정렬(H12). 시간 마감은 OPEN과 CLOSED 모두 진행 중이라 저장 상태로 나눠도 결과가 같다.
 */
@Getter
@RequiredArgsConstructor
public enum ActivityBucket {

	ONGOING("ongoing", EnumSet.of(RecruitmentStatus.OPEN, RecruitmentStatus.CLOSED, RecruitmentStatus.PURCHASING,
			RecruitmentStatus.PURCHASE_CONFIRMED), Sort.by(Sort.Order.asc("deadlineAt"), Sort.Order.asc("id"))),
	DONE("done", EnumSet.of(RecruitmentStatus.COMPLETED),
			Sort.by(Sort.Order.desc("completedAt"), Sort.Order.desc("id"))),
	CANCELLED("cancelled", EnumSet.of(RecruitmentStatus.CANCELLED),
			Sort.by(Sort.Order.desc("cancelledAt"), Sort.Order.desc("id")));

	private final String value;

	private final Set<RecruitmentStatus> statuses;

	private final Sort sort;

	public static ActivityBucket from(String value) {
		return Arrays.stream(values()).filter(bucket -> bucket.value.equals(value)).findFirst()
				.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT));
	}

	public static ActivityBucket of(RecruitmentStatus status) {
		return Arrays.stream(values()).filter(bucket -> bucket.statuses.contains(status)).findFirst().orElseThrow();
	}

}
