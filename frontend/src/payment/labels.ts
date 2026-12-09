/**
 * 결제·환불·모의 정산 화면 문구. 상태 값은 서버 응답 그대로이며 여기서는 문구만 고른다.
 * 같은 상태라도 모집 단계에 따라 뜻이 다르다: 구매 시작 전의 환불은 참여자 결제 취소,
 * 확정 이후는 차액 환불, 취소된 모집은 모집 취소 환불이다(정책 5장).
 */
import type { PaymentState, SettlementHoldReason, SettlementStatus } from '../api/payments';
import type { RecruitmentStatus } from '../domain/types';

export const TEST_PAYMENT_LABEL = '테스트 결제 · 실제 돈이 나가지 않아요';
export const MOCK_SETTLEMENT_LABEL = '모의 정산 · 실제 지급 없음';

/** 구매 시작 전(결제·결제 취소가 가능한 단계) */
export const beforePurchase = (status: RecruitmentStatus) => status === 'OPEN' || status === 'CLOSED';
/** 구매 확정 이후(차액 환불·수령 확인 단계) */
export const afterConfirm = (status: RecruitmentStatus) => status === 'PURCHASE_CONFIRMED' || status === 'COMPLETED';

export type Tone = 'neutral' | 'progress' | 'done' | 'warn' | 'danger' | 'muted';

/** 결제 상태 표시(참여자·담당자 공통) */
export function paymentStateLabel(state: PaymentState, status: RecruitmentStatus, refundFailed = false): { text: string; tone: Tone } {
  switch (state) {
    case 'NOT_REQUIRED':
      return { text: '결제 대상 아님', tone: 'muted' };
    case 'UNPAID':
      return beforePurchase(status) ? { text: '결제 전', tone: 'warn' } : { text: '결제 미완료', tone: 'muted' };
    case 'CONFIRMING':
      return { text: '결제 확인 중', tone: 'progress' };
    case 'PAID':
      if (refundFailed) return { text: beforePurchase(status) ? '결제 취소 실패' : '환불 실패', tone: 'danger' };
      return { text: '결제 완료', tone: 'done' };
    case 'REFUND_PENDING':
      return { text: beforePurchase(status) ? '결제 취소 처리 중' : '환불 처리 중', tone: 'progress' };
    case 'PARTIALLY_REFUNDED':
      return refundFailed ? { text: '환불 실패', tone: 'danger' } : { text: '부분 환불 완료', tone: 'done' };
    case 'REFUNDED':
      return { text: beforePurchase(status) ? '결제 취소 · 환불 완료' : '환불 완료', tone: 'muted' };
  }
}

export const SETTLEMENT_LABEL: Record<SettlementStatus, string> = {
  WAITING: '정산 대기',
  ON_HOLD: '정산 보류',
  RELEASED: '모의 정산 완료',
};

export const HOLD_REASON_LABEL: Record<SettlementHoldReason, string> = {
  NON_RECEIPT: '미수령 신고',
  REFUND_INCOMPLETE: '환불 미완료',
};

export function settlementTone(status: SettlementStatus): Tone {
  return status === 'RELEASED' ? 'done' : status === 'ON_HOLD' ? 'danger' : 'progress';
}
