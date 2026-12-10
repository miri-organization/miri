/**
 * 픽업 실적(Task 10-2). 계약은 docs/design/feedback-improvement-design.md §3.2·§6과
 * docs/design/pickup-stats-trade-report-design.md 1장이다.
 *
 * - 참여자가 음료 수령을 확인한(A7) 정산 몫 한 건을 담당자 제공 1회, 그 참여자 수령 1회로 센다.
 * - 점수·완료율·등급은 없다. 두 값이 0이면 "확인된 픽업 이력 없음"으로 표시한다.
 * - 두 경로 모두 계정 일치 헤더 대상이다. 게스트 화면은 호출하지 않는다(비로그인 401).
 */
import { ApiError, apiRequest } from './client';
import { isCount, malformed } from './contribution';

export interface PickupStats {
  /** 담당자로서 음료를 전달해 수령이 확인된 횟수 */
  providedPickupCount: number;
  /** 참여자로서 음료 수령을 확인한 횟수 */
  receivedPickupCount: number;
}

export const hasPickupHistory = (stats: PickupStats) => stats.providedPickupCount > 0 || stats.receivedPickupCount > 0;

function checked(data: PickupStats): PickupStats {
  if (!isCount(data.providedPickupCount) || !isCount(data.receivedPickupCount)) throw malformed();
  return data;
}

/** 404는 실적 기능이 없는 서버(또는 없는 모집)다. 화면은 실적을 숨기고 기존 화면 그대로 둔다 */
async function orNull(load: () => Promise<PickupStats>): Promise<PickupStats | null> {
  try {
    return checked(await load());
  } catch (error) {
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
}

/** 내 픽업 실적 */
export function fetchMyPickupStats(signal?: AbortSignal) {
  return orNull(() => apiRequest<PickupStats>('/members/me/pickup-stats', { signal }));
}

/** 모집 담당자의 픽업 실적(로그인 회원) */
export function fetchHostPickupStats(id: number, signal?: AbortSignal) {
  return orNull(() => apiRequest<PickupStats>(`/recruitments/${id}/pickup-stats/host`, { signal }));
}
