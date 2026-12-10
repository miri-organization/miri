package com.miri.backend.activity.dto;

/**
 * 픽업 실적(Task 10-2). 참여자가 수령을 확인한 양수 정산 몫 한 건을 담당자 제공 1회, 그 참여자 수령 1회로 센 누적 건수다.
 * 두 값이 모두 0이면 확인된 픽업 이력이 없다. 점수·완료율과 회원 식별 정보는 담지 않는다.
 */
public record PickupStatsResponse(long providedPickupCount, long receivedPickupCount) {
}
