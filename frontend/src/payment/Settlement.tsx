/**
 * 음료 수령 확인과 모의 정산(9-F2, Task 9-4 A7·A8 계약). 실제 지급은 없다.
 *
 * - 참여자: A4 `settlement`가 있고 `receivedAt`이 없으면 "받았어요"(A7)를, 그중 보류 사유가 없는 정산 대기면 "받지 못했어요"(A8)도 보인다.
 *   응답(A4)을 그대로 화면 상태로 쓴다. 409 `PICKUP_ALREADY_CONFIRMED`는 A4를 다시 읽어 완료로 바꾼다.
 * - 담당자: A6의 정산 합계와 `receiptPendingCount`, 행의 `receivedAt`으로 참여자별 수령·정산을 보인다.
 * - 담당자의 픽업 완료(모집 완료)와 참여자의 수령 확인은 별개다. 정산은 참여자 확인과 필요한 환불 완료가 모두 있어야 끝난다.
 * - 버튼은 요청 하나가 끝날 때까지 막고, 실패한 쓰기는 자동으로 다시 보내지 않는다.
 */
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError, isAccountChanged } from '../api/client';
import {
  confirmPickupReceipt,
  isOutcomeUnknown,
  paymentErrorMessage,
  PICKUP_ISSUE_REASON_MAX,
  pickupIssueReasonError,
  reportPickupIssue,
  type MyPayment,
  type PaymentStatus,
  type PaymentStatusRow,
  type SettlementView,
} from '../api/payments';
import type { RecruitmentDetail } from '../api/recruitments';
import type { QueryState } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { Sheet } from '../components/Sheet';
import { useToast } from '../components/toast';
import { Button, Callout, Field, Section } from '../components/ui';
import { won } from '../domain/format';
import { whenSeoul } from '../domain/time';
import { HOLD_REASON_LABEL, SETTLEMENT_LABEL, settlementTone } from './labels';
import { AmountRows, MockSettlementBadge, StateTag } from './PaymentParts';
import s from './payment.module.css';

type PickupSheet = null | 'confirm' | 'issue';

const actionable = (status: RecruitmentDetail['status']) => status === 'PURCHASE_CONFIRMED' || status === 'COMPLETED';

function settlementText(settle: { status: SettlementView['status']; holdReason: SettlementView['holdReason'] }) {
  return settle.status === 'ON_HOLD' && settle.holdReason
    ? `${SETTLEMENT_LABEL.ON_HOLD} · ${HOLD_REASON_LABEL[settle.holdReason]}`
    : SETTLEMENT_LABEL[settle.status];
}

/** 참여자 수령 확인·미수령 신고 카드. 정산 몫이 있는 결제 필수 모집 참여자에게만 보인다 */
export function MyPickupSection({ r, payment, onStale, onReceived }: {
  r: RecruitmentDetail;
  payment: QueryState<MyPayment | null>;
  onStale: () => void;
  /** 수령이 기록됐을 때(A7 성공·이미 확인됨). 픽업 실적처럼 수령에 따라 바뀌는 값을 다시 읽는다(Task 10) */
  onReceived?: () => void;
}) {
  const { session } = useAuth();
  const { showToast } = useToast();
  const [sheet, setSheet] = useState<PickupSheet>(null);
  const [reason, setReason] = useState('');
  const [touched, setTouched] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const inFlight = useRef(false);
  const mounted = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const data = payment.data;
  const settle = data?.paymentRequired ? data.settlement : null;
  if (!data || !settle) return null;

  const now = new Date();
  const open = actionable(r.status);
  const canConfirm = open && settle.receivedAt === null;
  const canReport = canConfirm && settle.status === 'WAITING' && settle.holdReason === null;
  const reasonError = pickupIssueReasonError(reason);
  const current = () => mounted.current && Boolean(session?.isCurrent());

  const close = () => {
    if (busy) return;
    setSheet(null);
    setError(null);
  };

  async function submit(kind: Exclude<PickupSheet, null>) {
    if (inFlight.current || !session?.isCurrent()) return;
    if (kind === 'issue' && reasonError) {
      setTouched(true);
      return;
    }
    inFlight.current = true;
    setBusy(true);
    setError(null);
    try {
      const next = kind === 'confirm' ? await confirmPickupReceipt(r.recruitmentId) : await reportPickupIssue(r.recruitmentId, reason.trim());
      if (!current()) return;
      payment.setData(next);
      if (kind === 'confirm') onReceived?.();
      setSheet(null);
      setReason('');
      setTouched(false);
      showToast(kind === 'confirm' ? '음료를 받았다고 확인했어요' : '받지 못했다고 알렸어요. 정산이 보류돼요.');
    } catch (err) {
      if (!current()) return;
      const code = err instanceof ApiError ? err.code : '';
      if (code === 'PICKUP_ALREADY_CONFIRMED') {
        // 이미 기록된 수령이다. 서버 상태를 다시 읽어 완료로 보인다.
        setSheet(null);
        showToast(paymentErrorMessage(err));
        payment.reload();
        onReceived?.();
        return;
      }
      setError(paymentErrorMessage(err));
      if (code === 'INVALID_PICKUP_ISSUE_REASON' || code === 'INVALID_INPUT') return;
      if (isOutcomeUnknown(err) || (err instanceof ApiError && (err.status === 409 || err.status === 404)) || isAccountChanged(err)) {
        payment.reload();
        onStale();
      }
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(false);
    }
  }

  return (
    <Section title="음료 수령 · 정산" tone="private" aside={<MockSettlementBadge />}>
      <div className={s.headRow}>
        <StateTag tone={settlementTone(settle.status)}>{settlementText(settle)}</StateTag>
        <StateTag tone={settle.receivedAt ? 'done' : 'neutral'}>
          {settle.receivedAt ? `받았어요 · ${whenSeoul(settle.receivedAt, now)}` : '수령 확인 전'}
        </StateTag>
      </div>

      <div className={s.stack}>
        <AmountRows rows={[{ label: '담당자 정산 몫(확정 요청 금액)', amount: settle.amount }]} />
        <PickupGuide settle={settle} status={r.status} />

        {payment.error != null && (
          <Callout tone="warn" icon="alert" title="최신 정산 상태를 확인하지 못했어요"
            action={<Button size="sm" variant="secondary" onClick={payment.reload}>다시 조회</Button>}>
            {paymentErrorMessage(payment.error)}
          </Callout>
        )}

        {canConfirm && (
          <div className={s.actions}>
            <Button icon="check" disabled={busy} onClick={() => { setError(null); setSheet('confirm'); }}>받았어요</Button>
            {canReport && (
              <Button variant="secondary" disabled={busy} onClick={() => { setError(null); setSheet('issue'); }}>받지 못했어요</Button>
            )}
          </div>
        )}
      </div>

      <Sheet open={sheet === 'confirm' && canConfirm} onClose={close} title="음료를 받았나요?"
        footer={<>
          {error && <Callout tone="danger" icon="alert">{error}</Callout>}
          <Button block size="lg" disabled={busy} aria-busy={busy} onClick={() => void submit('confirm')}>
            {busy ? '확인하는 중…' : '받았어요'}
          </Button>
        </>}>
        <div className={s.stack}>
          <MockSettlementBadge />
          <p className={s.note}>
            확인하면 되돌릴 수 없어요.{' '}
            {settle.holdReason === 'REFUND_INCOMPLETE'
              ? '환불이 끝나지 않아 정산 보류는 그대로 남고 수령 사실만 기록돼요.'
              : `필요한 환불까지 끝나면 담당자 몫 ${won(settle.amount)}이 모의 정산돼요. 실제로 돈이 지급되지는 않아요.`}
          </p>
          {settle.holdReason === 'NON_RECEIPT' && <p className={s.note}>받지 못했다는 신고가 풀리고 정산 보류도 해제돼요.</p>}
        </div>
      </Sheet>

      <Sheet open={sheet === 'issue' && canReport} onClose={close} title="받지 못했나요?"
        footer={<>
          {error && <Callout tone="danger" icon="alert">{error}</Callout>}
          <Button block size="lg" variant="danger" disabled={busy || (touched && Boolean(reasonError))} aria-busy={busy}
            onClick={() => void submit('issue')}>
            {busy ? '알리는 중…' : '받지 못했다고 알리기'}
          </Button>
        </>}>
        <div className={s.stack}>
          <MockSettlementBadge />
          <p className={s.note}>
            알리면 담당자 몫의 정산이 보류돼요. 자동 환불이나 분쟁 처리는 없으니 담당자와 직접 이야기해 주세요. 나중에 받으면 "받았어요"로 보류를 풀 수 있어요.
          </p>
          <Field label="받지 못한 이유" value={reason} maxLength={PICKUP_ISSUE_REASON_MAX * 2}
            placeholder="예: 픽업 장소에 음료가 없었어요"
            error={touched ? reasonError : undefined}
            hint={`줄바꿈 없이 ${PICKUP_ISSUE_REASON_MAX}자까지 · ${[...reason.trim()].length}/${PICKUP_ISSUE_REASON_MAX}`}
            onChange={(event) => { setReason(event.target.value); setTouched(true); }} />
        </div>
      </Sheet>
    </Section>
  );
}

/** 정산 상태별 안내. A4 `settlement`와 모집 단계로만 고른다 */
function PickupGuide({ settle, status }: { settle: SettlementView; status: RecruitmentDetail['status'] }) {
  if (settle.status === 'RELEASED') {
    return (
      <Callout tone="success" icon="check" title="모의 정산이 끝났어요">
        수령 확인과 필요한 환불이 모두 끝나 담당자 몫이 모의 정산됐어요. 실제로 돈이 지급되지는 않아요.
      </Callout>
    );
  }
  if (settle.holdReason === 'REFUND_INCOMPLETE') {
    return (
      <Callout tone="danger" icon="alert" title="환불이 끝나지 않아 정산이 보류됐어요">
        차액 환불을 완료하지 못해 담당자 몫의 정산이 보류됐어요. 미리에는 보류를 푸는 기능이 없으니 담당자에게 알려 주세요.
        {settle.receivedAt === null && ' 음료를 받았다면 수령은 확인할 수 있어요.'}
      </Callout>
    );
  }
  if (settle.holdReason === 'NON_RECEIPT') {
    return (
      <Callout tone="warn" icon="alert" title="받지 못했다고 알렸어요">
        {settle.issueReason ? `사유: ${settle.issueReason}. ` : ''}담당자 몫의 정산이 보류돼요. 자동 환불은 없어요. 나중에 받았다면 "받았어요"를 눌러 주세요.
      </Callout>
    );
  }
  if (settle.receivedAt) {
    return (
      <Callout tone="info" icon="clock" title="수령을 확인했어요">
        필요한 환불이 끝나면 모의 정산이 완료돼요. 환불 상태는 내 결제에서 볼 수 있어요.
      </Callout>
    );
  }
  if (!actionable(status)) return null;
  return (
    <Callout tone="info" icon="info" title="음료를 받았다면 직접 확인해 주세요">
      {status === 'COMPLETED' ? '담당자가 픽업 완료를 눌렀어도 ' : ''}담당자의 픽업 완료와 별개로 참여자가 받았다고 확인해야 정산이 진행돼요. 받지 못했다면 "받지 못했어요"로 알려 주세요.
    </Callout>
  );
}

/** 담당자 모의 정산 요약(A6). 구매 확정 이후 결제 현황과 구매 관리 화면에 함께 쓴다 */
export function HostSettlementSummary({ data, rowAction }: {
  data: PaymentStatus;
  /** 정산 몫 행 끝에 붙일 행동(모집 상세의 거래 신고, Task 10-3). 없으면 표시만 한다 */
  rowAction?: (row: PaymentStatusRow) => ReactNode;
}) {
  const now = new Date();
  // 정산 몫은 구매 대상에게만 생기지만, 목록 구분과 무관하게 몫이 있는 행은 모두 보인다.
  const shares = [...data.participants, ...data.excludedParticipants].filter((row) => !row.host && row.settlementStatus !== null);
  const settled = data.waitingTotal + data.onHoldTotal + data.releasedTotal;
  const refunds = data.refundTotal + data.refundPendingTotal;
  const gap = data.paidTotal - settled - refunds;
  const nonReceipt = shares.filter((row) => row.holdReason === 'NON_RECEIPT');
  const received = shares.filter((row) => row.receivedAt !== null).length;
  const refundFailed = [...data.participants, ...data.excludedParticipants].some((row) => row.refundFailed);

  return (
    <div className={s.stack}>
      <div className={s.headRow}>
        <h3 className={s.groupTitle}>참여자 수령과 모의 정산</h3>
        <MockSettlementBadge />
      </div>

      {shares.length === 0 ? (
        <p className={s.note}>정산할 몫이 없어요. 요청 금액이 모두 0원이면 정산 없이 전액 환불돼요.</p>
      ) : (
        <>
          <dl className={s.counts}>
            <div><dt>수령 확인</dt><dd>{received}</dd></div>
            <div><dt>수령 확인 대기</dt><dd>{data.receiptPendingCount}</dd></div>
            {nonReceipt.length > 0 && <div><dt>미수령 신고</dt><dd>{nonReceipt.length}</dd></div>}
          </dl>

          <ul className={s.rows}>
            {shares.map((row) => (
              <li key={row.participationId} className={s.row}>
                <div className={s.who}>
                  <b>{row.nickname}</b>
                  <span>정산 몫 {won(row.settlementAmount ?? 0)} · {row.receivedAt ? `${whenSeoul(row.receivedAt, now)} 수령 확인` : '수령 확인 전'}</span>
                </div>
                <div className={s.rowTags}>
                  {row.settlementStatus && (
                    <StateTag tone={settlementTone(row.settlementStatus)}>
                      {settlementText({ status: row.settlementStatus, holdReason: row.holdReason })}
                    </StateTag>
                  )}
                  {rowAction?.(row)}
                </div>
              </li>
            ))}
          </ul>

          <AmountRows
            rows={[
              { label: '정산 대기', amount: data.waitingTotal > 0 ? data.waitingTotal : null },
              { label: '정산 보류', amount: data.onHoldTotal > 0 ? data.onHoldTotal : null },
              { label: '모의 정산 완료', amount: data.releasedTotal, total: true },
            ]}
            check={gap === 0
              ? `결제 ${won(data.paidTotal)} = 정산 몫 ${won(settled)} + 환불 ${won(refunds)}`
              : gap > 0 && refundFailed
                ? `결제 ${won(data.paidTotal)} = 정산 몫 ${won(settled)} + 환불 ${won(refunds)} + 환불하지 못한 금액 ${won(gap)}`
                : `결제 ${won(data.paidTotal)}와 정산 몫 ${won(settled)} + 환불 ${won(refunds)}이 ${won(Math.abs(gap))} 달라요. 결제 상태를 다시 확인해 주세요.`} />
        </>
      )}

      {nonReceipt.length > 0 && (
        <Callout tone="warn" icon="alert" title={`받지 못했다고 알린 참여자 ${nonReceipt.length}명`}>
          {nonReceipt.map((row) => row.nickname).join(', ')}. 그 몫의 정산은 보류되고 자동 환불은 없어요. 참여자가 나중에 받았다고 확인하면 보류가 풀려요.
        </Callout>
      )}
      <p className={s.small}>
        픽업 완료는 모집을 마치는 담당자 기록이에요. 정산은 참여자가 직접 받았다고 확인하고 필요한 환불이 끝나야 완료돼요.
      </p>
    </div>
  );
}
