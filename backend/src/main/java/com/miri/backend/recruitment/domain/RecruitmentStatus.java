package com.miri.backend.recruitment.domain;

/**
 * 저장 상태. 시간 마감은 저장하지 않으므로 API와 권한 검사는 {@link Recruitment#statusAt}의 논리 상태를 사용한다.
 * 값을 추가하면 V4의 ck_recruitment_status도 함께 바꿔야 한다.
 */
public enum RecruitmentStatus {

	OPEN,
	CLOSED,
	PURCHASING,
	PURCHASE_CONFIRMED,
	COMPLETED,
	CANCELLED

}
