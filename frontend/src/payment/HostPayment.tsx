/**
 * 담당자의 참여자 결제 현황(A6, 9-F1). 모집 상세의 "모인 주문" 아래에 놓는다. 별도 결제 관리 페이지는 없다.
 *
 * - 인원·금액·구매 대상 구분은 A6 응답 그대로다. 구매 시작 전에는 서버가 현재 결제 상태로 나눈 "예정" 값이다.
 * - 구매 시작을 서버가 막는 상태(결제 확인 중, 결제 취소 처리 중)와 단순 미결제 제외를 나눠 안내한다(정책 4장).
 * - 결과 미확정은 화면 진입 시 한 번, 그리고 "상태 다시 확인"으로만 재동기화(A10)한다(D18).
 */
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ApiError } from '../api/client';
import { paymentErrorMessage, syncPayments, type PaymentStatus, type PaymentStatusRow } from '../api/payments';
import type { RecruitmentDetail } from '../api/recruitments';
import type { QueryState } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { useToast } from '../components/toast';
import { Button, Callout, Section } from '../components/ui';
import { won } from '../domain/format';
import type { RecruitmentStatus } from '../domain/types';
import { afterConfirm, beforePurchase, paymentStateLabel } from './labels';
import { AmountRows, StateTag, TestPaymentBadge } from './PaymentParts';
import s from './payment.module.css';

export interface HostPaymentSync {
  busy: boolean;
  error: unknown;
  recheck: () => Promise<void>;
}

/** 담당자 재동기화. 진입 시 결과 미확정이 보이면 한 번만 부른다 */
export function useHostPaymentSync({ id, status, onStale }: { id: number; status: QueryState<PaymentStatus>; onStale: () => void }): HostPaymentSync {
  const { session } = useAuth();
  const { showToast } = useToast();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const inFlight = useRef(false);
  const mounted = useRef(false);
  const entrySynced = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const sync = async (quiet: boolean) => {
    if (inFlight.current || !session?.isCurrent()) return;
    inFlight.current = true;
    setBusy(true);
    setError(null);
    try {
      await syncPayments(id);
      if (!mounted.current || !session.isCurrent()) return;
      if (!quiet) showToast('결제 상태를 다시 확인했어요');
    } catch (err) {
      if (!mounted.current || !session.isCurrent()) return;
      if (!quiet || !(err instanceof ApiError && err.isNetworkError)) setError(err);
    } finally {
      inFlight.current = false;
      if (mounted.current && session.isCurrent()) {
        setBusy(false);
        status.reload();
        onStale();
      }
    }
  };

  const data = status.data;
  const unresolved = Boolean(data && (data.confirmingCount > 0 || data.refundPendingTotal > 0));
  useEffect(() => {
    if (entrySynced.current || !unresolved || status.loading || !session?.isCurrent()) return;
    entrySynced.current = true;
    void sync(true);
    // 처음 미확정이 보일 때만 판단한다.
  }, [unresolved, status.loading, session]);

  return { busy, error, recheck: () => sync(false) };
}

/** 비담당 참여자 인원을 상태별로 센다 */
export function countPayments(data: PaymentStatus) {
  const rows = [...data.participants, ...data.excludedParticipants].filter((row) => !row.host);
  const count = (predicate: (row: PaymentStatusRow) => boolean) => rows.filter(predicate).length;
  return {
    paid: count((row) => row.paymentState === 'PAID' || row.paymentState === 'PARTIALLY_REFUNDED'),
    unpaid: count((row) => row.paymentState === 'UNPAID'),
    confirming: count((row) => row.paymentState === 'CONFIRMING'),
    refundPending: count((row) => row.paymentState === 'REFUND_PENDING'),
    refunded: count((row) => row.paymentState === 'REFUNDED'),
    refundFailed: count((row) => row.refundFailed),
    targets: data.participants.filter((row) => !row.host).length,
    excluded: data.excludedParticipants.length,
  };
}

/** 구매 시작 전 안내. 서버가 구매 시작을 막는 상태와 미결제 제외를 구분한다 */
export function StartGuide({ data, compact = false }: { data: PaymentStatus; compact?: boolean }) {
  const c = countPayments(data);
  const excluded = data.excludedParticipants.filter((row) => row.paymentState === 'UNPAID' || row.paymentState === 'REFUNDED');
  return (
    <div className={s.stack}>
      {c.confirming > 0 && (
        <Callout tone="danger" icon="alert" title={`결제 확인 중인 참여자 ${c.confirming}명`}>
          결제 승인 결과가 확인될 때까지 구매를 시작할 수 없어요. 잠시 후 상태를 다시 확인해 주세요.
        </Callout>
      )}
      {c.refundPending > 0 && (
        <Callout tone="danger" icon="alert" title={`결제 취소를 처리 중인 참여자 ${c.refundPending}명`}>
          결제 취소가 끝날 때까지 구매를 시작할 수 없어요. 잠시 후 상태를 다시 확인해 주세요.
        </Callout>
      )}
      {excluded.length > 0 && (
        <Callout tone="warn" icon="info" title={`결제하지 않은 참여자 ${excluded.length}명은 구매 대상에서 제외돼요`}>
          {compact ? excluded.map((row) => row.nickname).join(', ') + '. ' : ''}
          구매를 시작하는 순간 결제를 마친 참여자만 구매 목록과 수량에 들어가요. 제외된 주문은 이력으로만 남아요.
        </Callout>
      )}
      {c.targets === 0 && (
        <Callout tone="warn" icon="lock" title="결제를 마친 참여자가 아직 없어요">
          결제한 참여자가 없으면 구매를 시작할 수 없어요. 결제를 기다리거나 모집을 취소할 수 있어요.
        </Callout>
      )}
      {c.confirming === 0 && c.refundPending === 0 && excluded.length === 0 && c.targets > 0 && (
        <Callout tone="success" icon="check" title="모든 참여자가 결제를 마쳤어요">결제한 {c.targets}명의 주문으로 구매를 시작할 수 있어요.</Callout>
      )}
    </div>
  );
}

/** 담당자 결제 현황 카드. 결제 필수 모집에서만 보인다 */
export function HostPaymentSection({ r, status, sync, settlement }: {
  r: RecruitmentDetail;
  status: QueryState<PaymentStatus>;
  sync: HostPaymentSync;
  /** 확정 이후의 모의 정산 표시(9-F2). 없으면 결제·환불만 보인다 */
  settlement?: (data: PaymentStatus) => ReactNode;
}) {
  const { data, error, loading, reload } = status;
  const st = r.status;

  if (!data) {
    return (
      <Section title="참여자 결제 현황" tone="host">
        {error ? (
          <Callout tone="warn" icon="alert" title="결제 현황을 불러오지 못했어요"
            action={<Button size="sm" variant="secondary" onClick={reload}>결제 현황 다시 조회</Button>}>
            {paymentErrorMessage(error)}
          </Callout>
        ) : <p className={s.note} role="status">{loading ? '결제 현황을 불러오고 있어요.' : '결제 현황이 없어요.'}</p>}
      </Section>
    );
  }

  const c = countPayments(data);
  const before = beforePurchase(st);
  return (
    <Section title="참여자 결제 현황" tone="host">
      <div className={s.headRow}>
        <TestPaymentBadge />
      </div>
      <div className={s.stack}>
        <dl className={s.counts}>
          <div><dt>결제 완료</dt><dd>{c.paid}</dd></div>
          <div><dt>{before ? '결제 전' : '결제 미완료'}</dt><dd>{c.unpaid}</dd></div>
          {c.confirming > 0 && <div><dt>결제 확인 중</dt><dd>{c.confirming}</dd></div>}
          {c.refundPending > 0 && <div><dt>{before ? '결제 취소 처리 중' : '환불 처리 중'}</dt><dd>{c.refundPending}</dd></div>}
          {c.refunded > 0 && <div><dt>{before ? '결제 취소' : '환불 완료'}</dt><dd>{c.refunded}</dd></div>}
        </dl>

        {before && <StartGuide data={data} />}
        {st === 'CANCELLED' && (c.refundPending > 0 || c.refundFailed > 0) && (
          <Callout tone="warn" icon="clock" title="환불을 확인하지 못한 참여자가 있어요">
            모집 취소에 따른 테스트 환불이 끝나지 않았어요. 상태를 다시 확인해 주세요.
          </Callout>
        )}

        <RowGroup title={before ? '구매 대상(현재 결제 기준)' : '구매 대상'} rows={data.participants} status={st} />
        {data.excludedParticipants.length > 0 && (
          <RowGroup title={before ? '구매 제외 예정' : '결제 미완료로 구매 제외'} rows={data.excludedParticipants} status={st} />
        )}

        {!before && (
          <AmountRows rows={[
            { label: '결제 합계', amount: data.paidTotal },
            { label: '환불 완료', amount: data.refundTotal },
            { label: '환불 처리 중', amount: data.refundPendingTotal > 0 ? data.refundPendingTotal : null },
          ]} />
        )}
        {afterConfirm(st) && settlement?.(data)}

        {sync.error != null && <Callout tone="warn" icon="alert" title="결제 상태를 확인하지 못했어요">{paymentErrorMessage(sync.error)}</Callout>}
        <div className={s.actions}>
          <Button size="sm" variant="ghost" disabled={sync.busy || loading} aria-busy={sync.busy} onClick={() => void sync.recheck()}>
            {sync.busy ? '확인하는 중…' : '결제 상태 다시 확인'}
          </Button>
        </div>
      </div>
    </Section>
  );
}

function RowGroup({ title, rows, status }: { title: string; rows: PaymentStatusRow[]; status: RecruitmentStatus }) {
  return (
    <div>
      <h3 className={s.groupTitle}>{title}</h3>
      <ul className={s.rows}>
        {rows.map((row) => <PaymentRow key={row.participationId} row={row} status={status} />)}
      </ul>
    </div>
  );
}

function PaymentRow({ row, status }: { row: PaymentStatusRow; status: RecruitmentStatus }) {
  const label = paymentStateLabel(row.paymentState, status, row.refundFailed);
  const detail = row.host
    ? '담당자 본인 주문은 결제·정산 대상이 아니에요'
    : row.amount === null
      ? '결제 없음'
      : [
        `결제 ${won(row.amount)}`,
        row.refundedAmount > 0 ? `환불 ${won(row.refundedAmount)}` : null,
        row.refundPendingAmount > 0 ? `환불 처리 중 ${won(row.refundPendingAmount)}` : null,
      ].filter(Boolean).join(' · ');
  return (
    <li className={s.row}>
      <div className={s.who}>
        <b>{row.nickname}{row.host ? ' (담당자)' : ''}</b>
        <span>{detail}</span>
      </div>
      {!row.host && (
        <div className={s.rowTags}>
          <StateTag tone={label.tone}>{label.text}</StateTag>
          {row.partialCancelable === false && status === 'PURCHASING' && <StateTag tone="warn">부분 환불 불가</StateTag>}
        </div>
      )}
    </li>
  );
}
