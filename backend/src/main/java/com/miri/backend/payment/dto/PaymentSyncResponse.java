package com.miri.backend.payment.dto;

/**
 * 재동기화 결과(A10, 승인 부분). 대상은 시작한 지 30초가 지난 승인 처리 중 시도다. 화면은 이후 A4를 다시 조회한다.
 * 환불 재동기화와 담당자 현황(A6)은 Task 9-3이다.
 *
 * @param paid 이번에 결제 완료로 확정된 수
 * @param failed 이번에 실패로 확정된 수
 * @param confirming 아직 결과 미확정인 수(대상 전체 중 확정되지 않은 것)
 */
public record PaymentSyncResponse(int paid, int failed, int confirming) {
}
