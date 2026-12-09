/** 모집·공지·예상 복귀 시각 API. 계약은 docs/policies/recruitment-policy.md 12장, activity-policy.md 2·3장 */
import type { RecruitmentStatus, Role } from '../domain/types';
import { apiRequest } from './client';

export interface RecruitmentCafe {
  cafeId: number;
  name: string;
  /** 카페 판매 여부. 모집 참여 가능 여부 전체를 뜻하지 않는다 */
  active: boolean;
}

/** 목록 카드 */
export interface RecruitmentSummary {
  recruitmentId: number;
  title: string;
  cafe: RecruitmentCafe;
  pickupPlace: string;
  deadlineAt: string;
  expectedReturnAt: string;
  maxQuantity: number;
  orderedQuantity: number;
  remainingQuantity: number;
  /** 논리 상태(시간 마감 반영) */
  status: RecruitmentStatus;
  hostNickname: string;
}

export interface Notice {
  body: string;
  updatedAt: string;
}

/** 상세. 권한 판단은 viewerRole과 status로 한다 */
export interface RecruitmentDetail extends RecruitmentSummary {
  viewerRole: Role;
  createdAt: string;
  closedAt: string | null;
  purchaseStartedAt: string | null;
  confirmedAt: string | null;
  completedAt: string | null;
  cancelledAt: string | null;
  /** HOST·PARTICIPANT에게만 값이 있다 */
  cancelReason: string | null;
  /** HOST·PARTICIPANT에게만 값이 있다 */
  notice: Notice | null;
  /**
   * 결제 필수 모집인지(Task 9, 생성 시 서버 설정으로 고정). 결제 기능이 없는 서버는 필드가 없으며,
   * false·없음이면 결제 화면을 하나도 보이지 않고 기존 흐름 그대로다.
   */
  paymentRequired?: boolean;
}

export interface RecruitmentPage {
  items: RecruitmentSummary[];
  page: number;
  size: number;
  hasNext: boolean;
}

export type RecruitmentScope = 'open' | 'ongoing';

/** 작성·수정 요청. 시각은 오프셋이 있는 ISO-8601 */
export interface RecruitmentRequest {
  title: string;
  cafeId: number;
  pickupPlace: string;
  deadlineAt: string;
  expectedReturnAt: string;
  maxQuantity: number;
}

export const PAGE_SIZE = 20;

export function fetchRecruitments(scope: RecruitmentScope, page: number, signal?: AbortSignal) {
  const query = new URLSearchParams({ scope, page: String(page), size: String(PAGE_SIZE) });
  return apiRequest<RecruitmentPage>('/recruitments', { query, signal });
}

export function fetchRecruitment(id: number, signal?: AbortSignal) {
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}`, { signal });
}

export function createRecruitment(request: RecruitmentRequest) {
  return apiRequest<RecruitmentDetail>('/recruitments', { method: 'POST', json: request });
}

export function updateRecruitment(id: number, request: RecruitmentRequest) {
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}`, { method: 'PUT', json: request });
}

export function closeRecruitment(id: number) {
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}/close`, { method: 'POST' });
}

/**
 * 모집 취소. 구매 진행 중(PURCHASING) 취소는 실제로 구매하지 않았음을 확인해야 한다(`confirmNoPurchase`, 구매 정책 9장).
 * OPEN·CLOSED에서는 확인 값을 보내지 않는다.
 */
export function cancelRecruitment(id: number, reason: string, confirmNoPurchase?: true) {
  const json = confirmNoPurchase ? { reason, confirmNoPurchase } : { reason };
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}/cancel`, { method: 'POST', json });
}

export function saveNotice(id: number, body: string) {
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}/notice`, { method: 'PUT', json: { body } });
}

export function changeExpectedReturn(id: number, expectedReturnAt: string) {
  return apiRequest<RecruitmentDetail>(`/recruitments/${id}/expected-return`, {
    method: 'PATCH',
    json: { expectedReturnAt },
  });
}

/** 경로의 모집 ID. 숫자가 아니면 null(없는 모집으로 처리) */
export function parseRecruitmentId(value: string | null | undefined): number | null {
  if (!value || !/^[1-9]\d{0,17}$/.test(value)) return null;
  const id = Number(value);
  return Number.isSafeInteger(id) ? id : null;
}
