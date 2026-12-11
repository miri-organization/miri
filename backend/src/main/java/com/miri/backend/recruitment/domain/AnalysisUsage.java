package com.miri.backend.recruitment.domain;

/**
 * 구매 확정 당시 영수증 분석 활용 여부(OCR-14, 요구사항 5.2). 참여자에게는 확정 이후 이 값만 공개한다.
 * 값을 추가하면 V15의 ck_recruitment_confirm_summary도 바꿔야 한다.
 */
public enum AnalysisUsage {

	/** 영수증 슬롯이 등록된 적 없음 */
	NO_RECEIPT,

	/** 등록 이력은 있지만 분석 결과를 확정에 쓰지 않음(분석 실패·미사용 포함) */
	NOT_USED,

	/** 최신 유효 분석 결과를 검토해 확정에 사용 */
	USED

}
