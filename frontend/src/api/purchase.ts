/** 구매·픽업 API. 계약은 docs/policies/purchase-policy.md 3~9장 */
import type { PurchaseResult, RecruitmentStatus } from '../domain/types';
import { apiRequest } from './client';
import type { RecruitmentDetail } from './recruitments';

/** 서버의 품목 구매 결과. `actualQuantity: null`은 미확인, 0은 미구매 */
export type ApiPurchaseResult = 'UNCONFIRMED' | 'PURCHASED' | 'PARTIAL' | 'NOT_PURCHASED';

/** 남은 구매 확정 조건. 순서가 서버의 확정 검사 순서다 */
export type ConfirmBlocker =
  | 'ACTUAL_QUANTITY_UNCONFIRMED'
  | 'SHORTAGE_REASON_MISSING'
  | 'NOTHING_PURCHASED'
  | 'REQUESTED_AMOUNT_MISSING'
  | 'AMOUNT_RECHECK_REQUIRED';

export interface PurchaseSheetItem {
  orderItemId: number;
  menuId: number;
  menuName: string;
  options: { optionId: number; groupName: string; optionName: string; extraPrice: number }[];
  unitPrice: number;
  quantity: number;
  actualQuantity: number | null;
  shortageReason: string | null;
  result: ApiPurchaseResult;
}

export interface PurchaseSheetParticipant {
  participationId: number;
  nickname: string;
  host: boolean;
  items: PurchaseSheetItem[];
  /**
   * 적용 금액. 구매 진행 중에는 직접 고친 금액이 있으면 그 값, 없으면 자동 계산 금액(`referenceAmount`)이다.
   * 자동 계산 금액이 상한(1,000,000원)을 넘으면 null(직접 입력 필요). 자동 0원은 0, 담당자는 항상 null. 확정 이후에는 확정 금액
   */
  requestedAmount: number | null;
  autoZeroAmount: boolean;
  /** 담당자가 자동 계산 금액 대신 직접 고친 금액인지(확정 이후에는 확정 금액이 자동 계산 금액과 다른지) */
  amountManual: boolean;
  /** 직접 고친 금액이 있는 상태에서 구매 수량이 바뀌어 다시 확인해야 하는지. 자동 계산 금액은 수량을 따라가 항상 false */
  amountRecheckRequired: boolean;
  /** 자동 계산 금액: 기록된 실제 수량 × 주문 시점 한 잔 가격의 합 */
  referenceAmount: number;
  /**
   * 결제 필수 모집의 결제 금액이며 요청 금액의 상한이다(D6). 결제가 없는 참여자(담당자, 결제 필수가 아닌 모집)는 null,
   * 결제 기능이 없는 서버는 필드가 없다.
   */
  paidAmount?: number | null;
  /** false면 차액 환불을 할 수 없어 요청 금액이 결제 금액보다 작으면 정산이 보류된다(D7) */
  partialCancelable?: boolean | null;
}

/** 결제 미완료로 구매에서 제외된 참여자의 주문 이력(D4·D17). 품목은 실제 수량 0, 사유 "결제 미완료"로 기록돼 있다 */
export interface PurchaseExcludedParticipant {
  participationId: number;
  nickname: string;
  items: PurchaseSheetItem[];
  reason: 'UNPAID';
}

/** 담당자 구매 시트 */
export interface PurchaseSheet {
  recruitmentId: number;
  status: RecruitmentStatus;
  /** 결제 필수 모집은 구매 대상(담당자와 결제를 마친 참여자)만이다(D17) */
  participants: PurchaseSheetParticipant[];
  totalQuantity: number;
  totalActualQuantity: number;
  /** PURCHASING일 때만 값이 있다 */
  blockers: ConfirmBlocker[];
  /** 확정 이후 담당자 외 실제 수량 합이 0이면 true */
  nothingToDeliver: boolean;
  /** 결제 미완료 제외 이력(결제 필수 모집). 결제 기능이 없는 서버는 필드가 없다 */
  excludedParticipants?: PurchaseExcludedParticipant[];
  /** 구매 대상 인원(담당자 포함) */
  targetParticipantCount?: number;
  /** 확정 경로. 확정 전 null, 영수증 기능이 없는 서버는 필드가 없다 */
  confirmPath?: ConfirmPath | null;
  /** 확정 당시 영수증 분석 활용 여부. 확정 전 null */
  analysisUsage?: AnalysisUsage | null;
}

/** 수동 확정과 영수증 분석 결과를 활용한 확정 */
export type ConfirmPath = 'MANUAL' | 'AI_ASSISTED';
/** 영수증 없음 · 영수증은 있으나 분석 결과 미사용 · 분석 결과 활용 */
export type AnalysisUsage = 'NO_RECEIPT' | 'NOT_USED' | 'USED';

/** AI 활용 확정에 보내는 값. 화면이 확인한 최신 유효 분석과 두 버전이다 */
export interface AiAssistedConfirm {
  receiptRevision: number;
  analysisId: number;
  comparisonVersion: number;
  editVersion: number;
}

export interface PurchaseItemInput {
  orderItemId: number;
  actualQuantity: number;
  shortageReason: string | null;
}

/** `requestedAmount: null`은 직접 고친 금액을 지우고 자동 계산 금액으로 되돌린다 */
export interface PurchaseAmountInput {
  participationId: number;
  requestedAmount: number | null;
}

/** 참여자 본인의 구매 결과(내 주문 응답의 `purchase`). 확정 이후에만 값이 있다 */
export interface MyPurchase {
  items: { orderItemId: number; actualQuantity: number | null; shortageReason: string | null; result: ApiPurchaseResult }[];
  totalActualQuantity: number;
  /** 담당자 본인은 null */
  requestedAmount: number | null;
  /** 확정 당시 영수증 분석 활용 여부(참여자에게 공개하는 분석 정보는 이것뿐). 이전 데이터는 null */
  analysisUsage?: AnalysisUsage | null;
}

/** 요청 금액 상한(원) */
export const MAX_REQUESTED_AMOUNT = 1_000_000;
/** 미구매 사유 최대 길이(공백 제거 후) */
export const SHORTAGE_REASON_MAX = 100;

const base = (id: number) => `/recruitments/${id}`;

export function startPurchase(id: number) {
  return apiRequest<RecruitmentDetail>(`${base(id)}/purchase/start`, { method: 'POST' });
}

export function fetchPurchaseSheet(id: number, signal?: AbortSignal) {
  return apiRequest<PurchaseSheet>(`${base(id)}/purchase`, { signal });
}

export function recordPurchaseItems(id: number, items: PurchaseItemInput[]) {
  return apiRequest<PurchaseSheet>(`${base(id)}/purchase/items`, { method: 'PATCH', json: { items } });
}

export function applyAllPurchased(id: number, overwrite: boolean) {
  return apiRequest<PurchaseSheet>(`${base(id)}/purchase/apply-all`, { method: 'POST', json: { overwrite } });
}

export function savePurchaseAmounts(id: number, amounts: PurchaseAmountInput[]) {
  return apiRequest<PurchaseSheet>(`${base(id)}/purchase/amounts`, { method: 'PATCH', json: { amounts } });
}

/** 본문 없이 보내면 기존 수동 확정이다. AI 활용 확정은 기존 확정 조건을 모두 통과한 뒤 분석 조건을 추가로 검사한다 */
export function confirmPurchase(id: number, ai?: AiAssistedConfirm) {
  return apiRequest<PurchaseSheet>(`${base(id)}/purchase/confirm`, ai
    ? { method: 'POST', json: { mode: 'AI_ASSISTED', ...ai } }
    : { method: 'POST' });
}

/** 픽업 완료와 전달할 음료 없는 진행 종료는 같은 API다 */
export function completePickup(id: number) {
  return apiRequest<PurchaseSheet>(`${base(id)}/complete`, { method: 'POST' });
}

/** 서버 결과를 기존 화면 표시용 결과(컵 모양·라벨)로 바꾼다 */
export function resultMark(result: ApiPurchaseResult): PurchaseResult {
  switch (result) {
    case 'PURCHASED':
      return 'FULL';
    case 'NOT_PURCHASED':
      return 'NONE';
    default:
      return result;
  }
}

/** 미구매 사유 검사(서버 규칙과 같음: 줄바꿈·제어 문자 불가, 공백 제거 후 1~100자). 빈 값은 사유 없음 */
export function shortageReasonError(value: string): string | undefined {
  if (LINE_BREAK.test(value)) return '줄바꿈 없이 입력해 주세요';
  if (CONTROL.test(value)) return '사용할 수 없는 문자가 있습니다';
  if ([...value.trim()].length > SHORTAGE_REASON_MAX) return `${SHORTAGE_REASON_MAX}자까지 쓸 수 있습니다`;
  return undefined;
}

/** LF·CR과 유니코드 줄 구분자(U+2028, U+2029) */
const LINE_BREAK = new RegExp('[\r\n\u2028\u2029]');
const CONTROL = new RegExp('[\u0000-\u001f\u007f]');
