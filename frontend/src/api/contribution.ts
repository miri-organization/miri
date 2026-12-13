/**
 * 기여 포인트(Task 10-1). 계약은 docs/design/feedback-improvement-design.md §3.1·§6·§9와
 * docs/design/contribution-point-design.md 5장이다.
 *
 * - 결제 필수 모집에서 담당자가 아닌 회원이 처음 주문하면 1P를 예약한다. 음료 수령 확인(A7)으로 담당자에게 1P가 적립되고,
 *   철회·모집 취소·구매 제외·전량 미구매·요청 금액 0원·예약 7일 경과면 돌려받는다.
 * - 기존 주문의 수정·재결제는 다시 예약하지 않는다. 충전·현금화·양도·이력 화면은 없다.
 * - 회원별 조회라 공통 계층이 계정 일치 헤더(`X-Miri-Expected-Actor`)를 붙인다.
 */
import { ApiError, apiRequest } from './client';

export interface ContributionPoints {
  /** 지금 쓸 수 있는 포인트(기한이 지난 예약 포함) */
  availablePoints: number;
  /** 수령 확인을 기다리는 예약 포인트 */
  reservedPoints: number;
}

/** 새 참여 한 건에 예약하는 포인트 */
export const POINTS_PER_ORDER = 1;
/** 예약이 자동으로 돌아오는 기한(일) */
export const RESERVATION_DAYS = 7;

export const INSUFFICIENT_POINTS = 'INSUFFICIENT_CONTRIBUTION_POINTS';

/**
 * 내 기여 포인트. 포인트 기능이 없는 서버(404)는 null이며, 화면은 포인트 안내를 숨기고 기존 흐름을 유지한다(설계 §9).
 */
export async function fetchContributionPoints(signal?: AbortSignal): Promise<ContributionPoints | null> {
  try {
    const data = await apiRequest<ContributionPoints>('/members/me/contribution-points', { signal });
    if (!isCount(data.availablePoints) || !isCount(data.reservedPoints)) throw malformed();
    return data;
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
}

/** 주문 저장이 포인트 부족으로 거절됐을 때의 문구 */
export const INSUFFICIENT_POINTS_MESSAGE =
  `기여 포인트가 부족해 이 모집에 새로 참여할 수 없습니다. 예약된 포인트는 주문을 철회하거나 구매되지 않으면, 또는 예약 ${RESERVATION_DAYS}일 뒤에 돌아옵니다.`;

export function isInsufficientPoints(error: unknown): boolean {
  return error instanceof ApiError && error.code === INSUFFICIENT_POINTS;
}

export function isCount(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0;
}

export function malformed() {
  return new ApiError(200, 'UNEXPECTED_RESPONSE', '서버 응답을 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.');
}
