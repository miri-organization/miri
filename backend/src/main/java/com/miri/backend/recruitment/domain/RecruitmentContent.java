package com.miri.backend.recruitment.domain;

import java.time.Instant;

/**
 * {@link RecruitmentPolicy}로 정규화한 작성·수정 입력값. 카페는 활성 여부 검사 후 따로 전달한다.
 */
public record RecruitmentContent(String title, String pickupPlace, Instant deadlineAt, Instant expectedReturnAt,
		int maxQuantity) {
}
