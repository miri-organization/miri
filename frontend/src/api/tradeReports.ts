/**
 * 일반 거래 신고(Task 10-3). 계약은 docs/design/feedback-improvement-design.md §3.3·§6과
 * docs/design/pickup-stats-trade-report-design.md 2장이다.
 *
 * - 거래 = 양수 정산 몫 한 건. 참여자는 자기 몫으로 담당자를 신고하며 `participationId`를 보내지 않는다.
 *   담당자는 결제 현황(A6)의 `participationId`로 그 참여자를 신고한다. 피신고자 회원 ID는 보내지 않는다.
 * - 정산 몫·신고자 방향당 한 건이다. 다시 보내면 409 `TRADE_REPORT_ALREADY_EXISTS`(이미 접수됨).
 * - 접수만 한다. 정산 보류·환불·미수령 신고(A8)·포인트·픽업 실적을 바꾸지 않는다. 목록·수정·취소·심사는 없다.
 */
import { ApiError, apiRequest, errorMessage } from './client';

export type TradeReportReason = 'NO_SHOW' | 'ORDER_MISMATCH' | 'INAPPROPRIATE_CONDUCT' | 'OTHER';

export const TRADE_REPORT_REASONS: { value: TradeReportReason; label: string; hint: string }[] = [
  { value: 'NO_SHOW', label: '약속한 픽업에 오지 않았습니다', hint: '노쇼' },
  { value: 'ORDER_MISMATCH', label: '주문·구매 내역과 다릅니다', hint: '메뉴, 수량, 금액 불일치' },
  { value: 'INAPPROPRIATE_CONDUCT', label: '부적절한 행동을 했습니다', hint: '폭언, 무리한 요구 등' },
  { value: 'OTHER', label: '기타', hint: '위에 없는 문제' },
];

/** 설명 최대 길이(앞뒤 공백 제거 후, 코드 포인트) */
export const TRADE_REPORT_DETAIL_MAX = 300;

export const TRADE_REPORT_ALREADY_EXISTS = 'TRADE_REPORT_ALREADY_EXISTS';

export function submitTradeReport(id: number, reason: TradeReportReason, detail: string, participationId?: number) {
  const json = participationId === undefined ? { reason, detail } : { reason, detail, participationId };
  return apiRequest<{ reportId: number }>(`/recruitments/${id}/trade-reports`, { method: 'POST', json });
}

/** LF·CR과 유니코드 줄 구분자(U+2028, U+2029) */
const LINE_BREAK = /[\r\n\u2028\u2029]/;
/** C0·DEL·C1 제어 문자 */
const CONTROL = /[\u0000-\u001f\u007f-\u009f]/;

/** 설명 검사(서버 규칙: 공백 제거 후 1~300자, 줄바꿈·제어 문자 불가). 문제가 없으면 undefined */
export function tradeReportDetailError(value: string): string | undefined {
  if (LINE_BREAK.test(value)) return '줄바꿈 없이 한 문단으로 적어 주세요';
  if (CONTROL.test(value)) return '사용할 수 없는 문자가 있습니다';
  const length = [...value.trim()].length;
  if (length === 0) return '어떤 문제가 있었는지 적어 주세요';
  if (length > TRADE_REPORT_DETAIL_MAX) return `${TRADE_REPORT_DETAIL_MAX}자까지 쓸 수 있습니다`;
  return undefined;
}

export function tradeReportErrorMessage(error: unknown): string {
  if (!(error instanceof ApiError)) return errorMessage(error);
  switch (error.code) {
    case 'TRADE_REPORT_NOT_ACTIONABLE':
      return '구매가 확정됐거나 완료된 모집에서만 신고할 수 있습니다.';
    case 'TRADE_NOT_FOUND':
      return '신고할 수 있는 거래를 찾지 못했습니다. 정산 몫이 있는 거래의 당사자만 신고할 수 있습니다.';
    case TRADE_REPORT_ALREADY_EXISTS:
      return '이미 접수된 신고입니다.';
    case 'INVALID_INPUT':
      return '신고 유형과 내용을 다시 확인해 주세요.';
    default:
      return error.message;
  }
}
