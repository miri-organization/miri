/**
 * 구매 관리 화면의 결제 정보(9-F1). 기존 실제 수량·요청 금액 UI는 그대로 두고, 결제 필수 모집일 때만 끼워 넣는다.
 *
 * - 결제 금액(`paidAmount`)과 부분 취소 가능 여부(`partialCancelable`), 제외 이력(`excludedParticipants`)은 구매 시트 응답 그대로다.
 * - 요청 금액은 결제 금액을 넘을 수 없다(D6, 서버 409 `REQUESTED_AMOUNT_EXCEEDS_PAID`). 추가 결제는 없다.
 * - 화면의 "차액 환불 예정"은 구매 중 입력값과 확정 미리보기에서 계산한 안내일 뿐이다. 실제 환불 금액·완료는 확정 뒤 서버 응답(A6)으로만 표시한다.
 */
import type { ReactNode } from 'react';
import { paymentErrorMessage, type PaymentStatus, type PaymentStatusRow } from '../api/payments';
import type { PurchaseSheet, PurchaseSheetItem, PurchaseSheetParticipant } from '../api/purchase';
import type { QueryState } from '../api/useApiQuery';
import { Button, Callout, Section } from '../components/ui';
import { won } from '../domain/format';
import { HOLD_REASON_LABEL, paymentStateLabel } from './labels';
import { AmountRows, StateTag, TestPaymentBadge } from './PaymentParts';
import s from './payment.module.css';

/** 요청 금액 입력이 결제 금액을 넘는지. 결제가 없는 참여자는 검사하지 않는다 */
export function exceedsPaid(p: PurchaseSheetParticipant, text: string): boolean {
  return p.paidAmount != null && text !== '' && Number(text) > p.paidAmount;
}

/** 부분 환불 불가로 확정 시 정산이 보류될 참여자(D7): 0 < 요청 < 결제 */
export function holdOnConfirm(p: PurchaseSheetParticipant): boolean {
  return p.partialCancelable === false && p.paidAmount != null && p.requestedAmount != null
    && p.requestedAmount > 0 && p.requestedAmount < p.paidAmount;
}

/** 요청 금액 행 아래의 결제 정보 */
export function PaidAmountNote({ p, text, editing }: { p: PurchaseSheetParticipant; text: string; editing: boolean }) {
  if (p.host || p.paidAmount == null) return null;
  // 확정 뒤에는 예상치를 보이지 않는다. 실제 환불·보류는 결제와 차액 환불 패널이 서버 값(A6)으로 보여 준다.
  const requested = !editing ? null : text === '' ? null : Number(text);
  const over = requested !== null && requested > p.paidAmount;
  const refund = requested !== null && !over ? p.paidAmount - requested : null;
  const hold = p.partialCancelable === false && requested !== null && requested > 0 && requested < p.paidAmount;
  return (
    <div className={s.paidLine}>
      <span>결제 <b>{won(p.paidAmount)}</b></span>
      {/* 결제 금액 초과는 입력란 오류가 알려 준다. */}
      {refund !== null && refund > 0 && <span>{hold ? '차액' : '차액 환불 예정'} <b>{won(refund)}</b></span>}
      {editing && p.partialCancelable === false && <StateTag tone={hold ? 'danger' : 'warn'}>부분 환불 불가</StateTag>}
      {hold && <span>차액을 환불할 수 없어 확정하면 이 참여자의 정산이 보류돼요. 전액(결제 금액) 또는 0원(전액 환불)만 보류 없이 처리돼요.</span>}
    </div>
  );
}

/** 요청 금액 섹션 위 안내(D6, 설계서 4.3) */
export function PaymentAmountGuide() {
  return (
    <Callout tone="info" icon="info" title="결제 금액까지만 요청할 수 있어요">
      참여자는 주문 금액을 미리 테스트 결제했어요. 요청 금액은 결제 금액 이하로만 정할 수 있고 추가 결제는 없어요.
      실제 가격이 더 비싸면 그 품목을 미구매로 기록하거나 참여자와 서비스 밖에서 협의해 주세요. 확정하면 결제 금액과의 차액은 자동으로 환불돼요.
    </Callout>
  );
}

/** 결제 미완료로 제외된 주문 이력. 구매 목록·수량·인원에서 빠져 있고 수정할 수 없다 */
export function ExcludedParticipantsSection({ sheet }: { sheet: PurchaseSheet }) {
  const excluded = sheet.excludedParticipants ?? [];
  if (excluded.length === 0) return null;
  return (
    <Section title="결제 미완료로 제외된 주문" description="구매를 시작할 때 결제하지 않아 구매 목록과 수량, 인원에서 뺐어요. 주문 이력으로만 남고 바꿀 수 없어요.">
      <ul className={s.rows}>
        {excluded.map((person) => (
          <li key={person.participationId} className={`${s.row} ${s.excluded}`}>
            <div className={s.who}>
              <b>{person.nickname}</b>
              <span className={s.excludedItems}>{person.items.map(itemText).join(', ')}</span>
            </div>
            <StateTag tone="muted">결제 미완료</StateTag>
          </li>
        ))}
      </ul>
    </Section>
  );
}

function itemText(item: PurchaseSheetItem) {
  const options = item.options.map((o) => o.optionName).join(', ');
  return `${item.menuName}${options ? `(${options})` : ''} ×${item.quantity}`;
}

/** 구매 확정 확인 시트의 금액 요약. 저장된 요청 금액 기준 안내다 */
export function ConfirmRefundPreview({ sheet }: { sheet: PurchaseSheet }) {
  const payers = sheet.participants.filter((p) => !p.host && p.paidAmount != null);
  if (payers.length === 0) return null;
  const paid = payers.reduce((sum, p) => sum + (p.paidAmount ?? 0), 0);
  const requested = payers.reduce((sum, p) => sum + (p.requestedAmount ?? 0), 0);
  const holds = payers.filter(holdOnConfirm);
  const refundable = payers.filter((p) => !holdOnConfirm(p)).reduce((sum, p) => sum + Math.max(0, (p.paidAmount ?? 0) - (p.requestedAmount ?? 0)), 0);
  return (
    <div className={s.stack}>
      <TestPaymentBadge />
      <AmountRows rows={[
        { label: '결제 합계', amount: paid },
        { label: '확정 요청 금액 합계', amount: requested },
        { label: '차액 환불 예정', amount: refundable, total: true },
      ]} />
      {holds.length > 0 && (
        <Callout tone="warn" icon="alert" title={`부분 환불 불가 ${holds.length}명은 정산이 보류돼요`}>
          {holds.map((p) => p.nickname).join(', ')}. 차액을 환불할 수 없어 환불 실패로 기록되고 그 몫의 정산이 보류돼요.
        </Callout>
      )}
      <p className={s.small}>확정하면 차액 환불을 바로 요청해요. 환불 완료 여부는 확정 뒤 결제 서비스의 응답으로 표시돼요.</p>
    </div>
  );
}

/** 확정 이후 참여자별 결제·차액 환불 상태(A6) */
export function PurchaseRefundPanel({ sheet, status, onRecheck, rechecking, recheckError, children }: {
  sheet: PurchaseSheet;
  status: QueryState<PaymentStatus>;
  onRecheck: () => void;
  rechecking: boolean;
  recheckError: unknown;
  /** 모의 정산 요약(9-F2) */
  children?: ReactNode;
}) {
  const { data, error, loading, reload } = status;
  const requestedOf = new Map(sheet.participants.map((p) => [p.participationId, p.requestedAmount]));
  return (
    <Section title="결제와 차액 환불" tone="host" aside={<TestPaymentBadge />}>
      {!data ? (
        error ? (
          <Callout tone="warn" icon="alert" title="결제 현황을 불러오지 못했어요"
            action={<Button size="sm" variant="secondary" onClick={reload}>결제 현황 다시 조회</Button>}>
            {paymentErrorMessage(error)}
          </Callout>
        ) : <p className={s.note} role="status">{loading ? '결제 현황을 불러오고 있어요.' : '결제 현황이 없어요.'}</p>
      ) : (
        <div className={s.stack}>
          <ul className={s.rows}>
            {data.participants.filter((row) => !row.host).map((row) => (
              <RefundRow key={row.participationId} row={row} requested={requestedOf.get(row.participationId) ?? null} status={sheet.status} />
            ))}
          </ul>
          <AmountRows rows={[
            { label: '결제 합계', amount: data.paidTotal },
            { label: '환불 완료', amount: data.refundTotal },
            { label: '환불 처리 중', amount: data.refundPendingTotal > 0 ? data.refundPendingTotal : null },
          ]} />
          {data.participants.some((row) => row.refundFailed) && (
            <Callout tone="danger" icon="alert" title="환불에 실패한 참여자가 있어요">
              그 몫의 정산은 보류돼요. 미리에는 보류를 푸는 기능이 없어요.
            </Callout>
          )}
          {children}
          {recheckError != null && <Callout tone="warn" icon="alert" title="결제 상태를 확인하지 못했어요">{paymentErrorMessage(recheckError)}</Callout>}
          <div className={s.actions}>
            <Button size="sm" variant="ghost" disabled={rechecking || loading} aria-busy={rechecking} onClick={onRecheck}>
              {rechecking ? '확인하는 중…' : '결제 상태 다시 확인'}
            </Button>
          </div>
        </div>
      )}
    </Section>
  );
}

function RefundRow({ row, requested, status }: { row: PaymentStatusRow; requested: number | null; status: PurchaseSheet['status'] }) {
  const label = paymentStateLabel(row.paymentState, status, row.refundFailed);
  const parts = [
    row.amount !== null ? `결제 ${won(row.amount)}` : null,
    requested !== null ? `요청 ${won(requested)}` : null,
    row.refundedAmount > 0 ? `환불 ${won(row.refundedAmount)}` : null,
    row.refundPendingAmount > 0 ? `환불 처리 중 ${won(row.refundPendingAmount)}` : null,
  ].filter(Boolean);
  return (
    <li className={s.row}>
      <div className={s.who}>
        <b>{row.nickname}</b>
        <span>{parts.join(' · ')}</span>
      </div>
      <div className={s.rowTags}>
        <StateTag tone={label.tone}>{label.text}</StateTag>
        {row.holdReason === 'REFUND_INCOMPLETE' && <StateTag tone="danger">정산 보류 · {HOLD_REASON_LABEL.REFUND_INCOMPLETE}</StateTag>}
      </div>
    </li>
  );
}
