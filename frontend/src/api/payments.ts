/**
 * 결제·환불·수령 확인 API(결제 필수 모집, Task 9). 계약은 docs/policies/payment-policy.md 8·9장과
 * docs/design/payment-design.md 7장(A1~A10)이다.
 *
 * - 모든 경로는 `/recruitments/{id}` 아래라 공통 계층이 세션·CSRF·계정 일치 헤더(`X-Miri-Expected-Actor`)를 적용한다.
 * - 결제 성공·환불 완료·정산 상태는 서버 응답으로만 판단한다. 화면에서 상태를 확정하거나 가짜 성공을 만들지 않는다.
 * - 테스트 결제다. 실제 돈은 이동하지 않으며, 정산은 모의 정산(실제 지급 없음)이다.
 */
import { ApiError, apiRequest, errorMessage } from './client';

/** 참여자 결제 표시 상태(서버 `MyPaymentResponse.State`, 설계서 5.4) */
export type PaymentState =
  /** 결제 필수가 아닌 모집이거나 담당자 본인 */
  | 'NOT_REQUIRED'
  /** 유효 결제 없음(결제창만 열었거나 실패한 시도 포함) */
  | 'UNPAID'
  /** 승인 처리 중이거나 결과 미확정 */
  | 'CONFIRMING'
  | 'PAID'
  /** 진행 중·결과 미확정 환불이 있음(결제 취소 처리 중 또는 환불 처리 중) */
  | 'REFUND_PENDING'
  | 'PARTIALLY_REFUNDED'
  | 'REFUNDED';

export type PaymentProvider = 'TOSS' | 'FAKE';
export type SettlementStatus = 'WAITING' | 'ON_HOLD' | 'RELEASED';
export type SettlementHoldReason = 'NON_RECEIPT' | 'REFUND_INCOMPLETE';

/** 모의 정산 몫(실제 지급 없음) */
export interface SettlementView {
  status: SettlementStatus;
  /** 정산 몫 = 확정 요청 금액 */
  amount: number;
  holdReason: SettlementHoldReason | null;
  /** 참여자가 처음 수령을 확인한 시각(A7). 확인 전이면 null. 환불 상태와 독립이다 */
  receivedAt: string | null;
  /** 본인이 신고한 미수령 사유(A8). 수령 확인으로 보류가 풀리면 null */
  issueReason: string | null;
}

/** 내 결제 상태(A4). A2·A5·A7·A8 응답도 같은 형태다 */
export interface MyPayment {
  paymentRequired: boolean;
  testMode: boolean;
  state: PaymentState;
  provider: PaymentProvider | null;
  orderId: string | null;
  /** 결제 금액(서버가 결제 준비 때 계산·저장) */
  amount: number | null;
  /** 완료가 확인된 환불 합계 */
  refundedAmount: number;
  /** 진행 중·결과 미확정 환불 합계 */
  refundPendingAmount: number;
  /** 유효 결제(승인 처리 중이거나 환불 완료 금액 < 결제 금액)가 있어 주문을 바꿀 수 없는지 */
  orderLocked: boolean;
  approvedAt: string | null;
  /** 가장 최근 환불 요청이 확정 실패로 끝났는지 */
  refundFailed: boolean;
  settlement: SettlementView | null;
}

/** 결제 준비 결과(A1). 이 값으로 토스 결제창을 연다 */
export interface PreparedPayment {
  orderId: string;
  amount: number;
  orderName: string;
  customerKey: string;
  provider: PaymentProvider;
  testMode: boolean;
}

/** 담당자 결제 현황 행(A6) */
export interface PaymentStatusRow {
  participationId: number;
  nickname: string;
  host: boolean;
  paymentState: PaymentState;
  amount: number | null;
  refundedAmount: number;
  refundPendingAmount: number;
  refundFailed: boolean;
  partialCancelable: boolean | null;
  settlementStatus: SettlementStatus | null;
  settlementAmount: number | null;
  holdReason: SettlementHoldReason | null;
  /** 참여자가 수령을 확인한 시각. 담당자의 모집 완료와 별개다. 미수령 신고 사유는 담당자에게 오지 않는다 */
  receivedAt: string | null;
}

/** 담당자 결제 현황(A6). 구매 시작 전에는 현재 결제 상태로 구매 대상·제외를 나눈 값이다 */
export interface PaymentStatus {
  testMode: boolean;
  participants: PaymentStatusRow[];
  excludedParticipants: PaymentStatusRow[];
  paidTotal: number;
  refundTotal: number;
  refundPendingTotal: number;
  waitingTotal: number;
  onHoldTotal: number;
  releasedTotal: number;
  confirmingCount: number;
  /** 정산 몫이 있지만 수령을 확인하지 않은 참여자 수 */
  receiptPendingCount: number;
}

/** 재동기화 결과(A10). 건수만 오므로 화면은 이어서 A4 또는 A6을 다시 읽는다 */
export interface PaymentSyncResult {
  paid: number;
  failed: number;
  confirming: number;
  refunded: number;
  refundFailed: number;
  refundPending: number;
}

const base = (id: number) => `/recruitments/${id}/payments`;

/** A1 결제 준비. 금액은 서버가 주문 스냅샷으로 계산한다 */
export function preparePayment(id: number) {
  return apiRequest<PreparedPayment>(base(id), { method: 'POST' });
}

/**
 * A2 결제 승인. 결제창 복귀 쿼리의 `paymentKey`, `amount`를 그대로 보낸다(서버가 저장 금액과 비교).
 * 200이면 결제 완료, 202면 결과 미확정이며 두 경우 모두 본문은 A4다(`state`로 구분).
 */
export function confirmPayment(id: number, orderId: string, paymentKey: string, amount: number) {
  return apiRequest<MyPayment>(`${base(id)}/${encodeURIComponent(orderId)}/confirm`, {
    method: 'POST',
    json: { paymentKey, amount },
  });
}

/** A4 내 결제 상태. 참여하지 않았으면(철회 포함) null */
export async function fetchMyPayment(id: number, signal?: AbortSignal): Promise<MyPayment | null> {
  try {
    return await apiRequest<MyPayment>(`${base(id)}/me`, { signal });
  } catch (error) {
    if (error instanceof ApiError && error.status === 404 && error.code === 'PARTICIPATION_NOT_FOUND') return null;
    throw error;
  }
}

/** A5 결제 취소(구매 시작 전, 남은 금액 전체 환불). 처리 중·실패도 200이며 결과는 본문 상태로 본다 */
export function cancelMyPayment(id: number) {
  return apiRequest<MyPayment>(`${base(id)}/me/cancel`, { method: 'POST' });
}

/** A6 담당자 결제 현황 */
export function fetchPaymentStatus(id: number, signal?: AbortSignal) {
  return apiRequest<PaymentStatus>(base(id), { signal });
}

/** A10 재동기화. 화면 진입 시 한 번과 사용자의 "상태 다시 확인"으로만 부른다(D18, 자동 폴링 없음) */
export function syncPayments(id: number) {
  return apiRequest<PaymentSyncResult>(`${base(id)}/sync`, { method: 'POST' });
}

const pickupBase = (id: number) => `/recruitments/${id}/participations/me`;

/** A7 수령 확인. 응답은 A4 */
export function confirmPickupReceipt(id: number) {
  return apiRequest<MyPayment>(`${pickupBase(id)}/pickup-confirmation`, { method: 'POST' });
}

/** A8 미수령 신고. 사유는 공백 제거 후 1~100자, 줄바꿈 불가. 응답은 A4 */
export function reportPickupIssue(id: number, reason: string) {
  return apiRequest<MyPayment>(`${pickupBase(id)}/pickup-issue`, { method: 'POST', json: { reason } });
}

/** 결제 금액 허용 범위(D15) */
export const MIN_PAYMENT_AMOUNT = 100;
export const MAX_PAYMENT_AMOUNT = 1_000_000;
/** 미수령 사유 최대 길이(공백 제거 후) */
export const PICKUP_ISSUE_REASON_MAX = 100;

/** 미수령 사유 검사(서버 규칙: 공백 제거 후 1~100자, 줄바꿈·제어 문자 불가). 문제가 없으면 undefined */
export function pickupIssueReasonError(value: string): string | undefined {
  if (LINE_BREAK.test(value)) return '줄바꿈 없이 입력해 주세요';
  if (CONTROL.test(value)) return '사용할 수 없는 문자가 있습니다';
  const length = [...value.trim()].length;
  if (length === 0) return '받지 못한 이유를 적어 주세요';
  if (length > PICKUP_ISSUE_REASON_MAX) return `${PICKUP_ISSUE_REASON_MAX}자까지 쓸 수 있습니다`;
  return undefined;
}

/** LF·CR과 유니코드 줄 구분자(U+2028, U+2029) */
const LINE_BREAK = new RegExp('[\r\n  ]');
/** C0·DEL·C1 제어 문자 */
const CONTROL = new RegExp('[\u0000-\u001f\u007f-\u009f]');

/** 결과를 알 수 없는 실패(네트워크·5xx·응답 해석 실패·계정 확인 실패). 서버 상태를 다시 읽어야 한다 */
export function isOutcomeUnknown(error: unknown): boolean {
  if (!(error instanceof ApiError)) return true;
  return error.isNetworkError || error.code === 'UNEXPECTED_RESPONSE' || error.code === 'UNVERIFIED_ACTOR'
    || (error.status >= 500 && error.code !== 'PAYMENT_PROVIDER_UNAVAILABLE' && error.code !== 'PAYMENT_GATEWAY_UNAVAILABLE');
}

/**
 * 결제 관련 오류 코드의 화면 문구. 다음 행동을 알려 주는 문구가 필요한 코드만 바꾸고, 나머지는 서버 메시지를 쓴다.
 * 승인 처리 중 구매 시작 409는 서버 메시지에 확인 중 인원 수가 들어 있으므로 그대로 쓴다.
 */
export function paymentErrorMessage(error: unknown): string {
  if (!(error instanceof ApiError)) return errorMessage(error);
  switch (error.code) {
    case 'PAYMENT_NOT_OPEN':
      return '구매가 시작됐거나 취소된 모집이라 결제할 수 없습니다.';
    case 'PAYMENT_IN_PROGRESS':
      return '결제 승인을 확인하는 중입니다. 잠시 후 상태를 다시 확인해 주세요.';
    case 'PAYMENT_ALREADY_COMPLETED':
      return '이미 결제를 마쳤습니다.';
    case 'PAYMENT_AMOUNT_OUT_OF_RANGE':
      return `결제는 ${MIN_PAYMENT_AMOUNT.toLocaleString('ko-KR')}원~${MAX_PAYMENT_AMOUNT.toLocaleString('ko-KR')}원만 할 수 있습니다. 주문 금액을 확인해 주세요.`;
    case 'PAYMENT_AMOUNT_MISMATCH':
      return '결제창의 금액이 결제 준비 금액과 달라 승인하지 않았습니다. 다시 결제해 주세요.';
    case 'PAYMENT_EXPIRED':
      return '결제 준비 후 30분이 지나 승인하지 않았습니다. 다시 결제해 주세요.';
    case 'PAYMENT_ORDER_CHANGED':
      return '결제 준비 뒤 주문이 바뀌어 승인하지 않았습니다. 바뀐 주문으로 다시 결제해 주세요.';
    case 'PAYMENT_REJECTED':
      return '결제가 승인되지 않았습니다. 다시 결제해 주세요.';
    case 'PAYMENT_FAILED':
      return '이 결제 시도는 실패로 끝났습니다. 다시 결제해 주세요.';
    case 'PAYMENT_NOT_FOUND':
      return '이 계정의 결제 시도를 찾지 못했습니다. 결제를 시작한 계정으로 로그인했는지 확인해 주세요.';
    case 'PAYMENT_NOT_CANCELLABLE':
      return '구매가 시작됐거나 취소할 결제가 없어 결제를 취소할 수 없습니다.';
    case 'ORDER_LOCKED_BY_PAYMENT':
      return '결제했거나 결제·취소를 처리하는 중이라 주문을 바꿀 수 없습니다. 바꾸려면 먼저 결제를 취소해 주세요.';
    case 'PAYMENT_GATEWAY_UNAVAILABLE':
      return '결제 서비스에 연결하지 못했습니다. 잠시 후 상태를 다시 확인해 주세요.';
    case 'PAYMENT_PROVIDER_UNAVAILABLE':
      return '이 결제를 처리한 결제 서비스를 지금 사용할 수 없습니다. 상태는 바뀌지 않았습니다. 관리자에게 문의해 주세요.';
    case 'NO_PAID_PARTICIPANTS':
      return '결제를 마친 참여자가 없어 구매를 시작할 수 없습니다. 참여자의 결제를 기다리거나 모집을 취소해 주세요.';
    case 'PAYMENT_REFUND_IN_PROGRESS':
      return '결제 취소를 처리하는 참여자가 있어 지금은 구매를 시작할 수 없습니다. 상태를 다시 확인해 주세요.';
    case 'SETTLEMENT_NOT_ACTIONABLE':
      return '지금은 수령 확인이나 미수령 신고를 할 수 없습니다. 상태를 다시 확인해 주세요.';
    case 'PICKUP_ALREADY_CONFIRMED':
      return '이미 수령을 확인했습니다.';
    case 'SETTLEMENT_NOT_FOUND':
      return '이 모집에 내 정산 몫이 없습니다.';
    default:
      return error.message;
  }
}
