/** 내 활동 API. 계약은 docs/policies/activity-policy.md 4장 */
import { apiRequest } from './client';
import type { RecruitmentSummary } from './recruitments';

/** `hosted` 작성한 모집(담당자 본인 주문 포함), `joined` 참여한 모집(담당자가 내가 아닌 모집) */
export type ActivityRelation = 'hosted' | 'joined';
/** `ongoing` OPEN~PURCHASE_CONFIRMED, `done` COMPLETED, `cancelled` CANCELLED */
export type ActivityBucket = 'ongoing' | 'done' | 'cancelled';

export interface MyActivityItem extends RecruitmentSummary {
  /** 내 주문 수량 합. 작성한 모집에서 본인 주문이 없으면 0 */
  myQuantity: number;
  /** 구매 확정·완료에서만 값이 있다. 담당자 외 실제 구매 수량 합이 0이면 true */
  nothingToDeliver: boolean | null;
}

export interface MyActivityPage {
  relation: ActivityRelation;
  bucket: ActivityBucket;
  items: MyActivityItem[];
  /** 선택한 relation 전체의 탭별 개수(목록과 같은 스냅샷) */
  counts: Record<ActivityBucket, number>;
  page: number;
  size: number;
  hasNext: boolean;
}

export const ACTIVITY_PAGE_SIZE = 20;

/** 빈 값은 서버가 400으로 거부하므로 항상 유효한 값만 보낸다 */
export function fetchMyActivity(relation: ActivityRelation, bucket: ActivityBucket, page: number, signal?: AbortSignal, size = ACTIVITY_PAGE_SIZE) {
  const query = new URLSearchParams({ relation, bucket, page: String(page), size: String(size) });
  return apiRequest<MyActivityPage>('/members/me/recruitments', { query, signal });
}

/** 관계 전체의 모집 수(서버 `counts` 세 값의 합). 내 정보 요약용으로 항목은 1개만 받는다 */
export async function fetchActivityTotal(relation: ActivityRelation, signal?: AbortSignal) {
  const { counts } = await fetchMyActivity(relation, 'ongoing', 0, signal, 1);
  return counts.ongoing + counts.done + counts.cancelled;
}
