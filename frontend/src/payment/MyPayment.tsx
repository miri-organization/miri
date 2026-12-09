/**
 * 참여자 본인의 결제·결제 취소(9-F1). 모집 상세의 "내 주문" 옆에 놓는다.
 *
 * - 표시 상태와 금액은 A4(`GET /payments/me`) 응답만 쓴다. 결제창 결과나 리다이렉트로 성공을 판단하지 않는다.
 * - 결제하기: A1(서버가 금액 계산) → 토스 결제창. 닫기·거절은 서버 호출 없이 안내만 한다.
 * - 결제 취소(A5)는 구매 시작 전에만, 남은 금액 전체다. 처리 중·실패·완료를 응답 상태로 보여 준다.
 * - 결과 미확정(승인 확인 중·환불 처리 중)은 화면 진입 시 한 번, 그리고 "상태 다시 확인"을 누를 때만 재동기화(A10)한다(D18).
 * - 버튼은 요청 하나가 끝날 때까지 막는다. 결과를 알 수 없는 실패면 서버 상태를 다시 읽는다. 실패한 쓰기는 자동으로 다시 보내지 않는다.
 */
import { useEffect, useRef, useState } from 'react';
import { ApiError, isAccountChanged } from '../api/client';
import type { MyOrder } from '../api/orders';
import {
  cancelMyPayment,
  isOutcomeUnknown,
  MAX_PAYMENT_AMOUNT,
  MIN_PAYMENT_AMOUNT,
  paymentErrorMessage,
  preparePayment,
  syncPayments,
  type MyPayment,
} from '../api/payments';
import type { RecruitmentDetail } from '../api/recruitments';
import type { QueryState } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { Sheet } from '../components/Sheet';
import { useToast } from '../components/toast';
import { Button, Callout, Section } from '../components/ui';
import { won } from '../domain/format';
import { afterConfirm, beforePurchase, paymentStateLabel } from './labels';
import { AmountRows, StateTag, TestPaymentBadge } from './PaymentParts';
import { openTossCardPayment, tossConfig, tossConfigMessage, TossWindowError } from './tossPayments';
import s from './payment.module.css';

export interface PayNotice {
  tone: 'info' | 'warn' | 'danger' | 'success';
  title: string;
  text?: string;
}

type Busy = null | 'pay' | 'cancel' | 'sync';

export interface MyPaymentActions {
  busy: Busy;
  notice: PayNotice | null;
  pay: () => Promise<void>;
  cancel: () => Promise<boolean>;
  recheck: () => Promise<void>;
  /** 결제하기를 보여 줄 수 있는 상태인지(서버 상태 기준) */
  canPay: boolean;
}

/**
 * 참여자 결제 행위. 결제 상태 조회(`payment`)는 상세 화면이 회원 세션에 묶어 만든다(계정이 바뀌면 버려진다).
 * `onStale`은 모집 상태가 바뀌었을 수 있을 때 상세를 다시 읽는다.
 */
export function useMyPaymentActions({ id, r, payment, order, initialNotice, onStale }: {
  id: number;
  r: RecruitmentDetail | undefined;
  payment: QueryState<MyPayment | null>;
  order: MyOrder | null | undefined;
  initialNotice: PayNotice | null;
  onStale: () => void;
}): MyPaymentActions {
  const { session } = useAuth();
  const { showToast } = useToast();
  const [busy, setBusy] = useState<Busy>(null);
  const [notice, setNotice] = useState<PayNotice | null>(initialNotice);
  const inFlight = useRef(false);
  const mounted = useRef(false);
  const entrySynced = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  const current = () => mounted.current && Boolean(session?.isCurrent());
  const data = payment.data;
  const canPay = Boolean(r && data && order && order.items.length > 0 && data.paymentRequired && payableState(data) && beforePurchase(r.status));

  /** 요청 하나만 보낸다. 결과를 모르는 실패나 상태 충돌이면 서버 상태를 다시 읽는다 */
  async function run(kind: Exclude<Busy, null>, action: () => Promise<void>) {
    if (inFlight.current || !session?.isCurrent()) return;
    inFlight.current = true;
    setBusy(kind);
    try {
      await action();
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(null);
    }
  }

  const refreshAfterError = (error: unknown) => {
    if (!current()) return;
    payment.reload();
    if (isAccountChanged(error) || (error instanceof ApiError && (error.status === 409 || error.status === 404)) || isOutcomeUnknown(error)) onStale();
  };

  const pay = () => run('pay', async () => {
    setNotice(null);
    const config = tossConfig();
    if (!config.ready) {
      setNotice({ tone: 'danger', title: '결제창을 열 수 없어요', text: tossConfigMessage(config.reason) });
      return;
    }
    try {
      const prepared = await preparePayment(id);
      if (!current()) return;
      if (prepared.provider !== 'TOSS' || !prepared.testMode) {
        // 서버가 Fake 공급자로 설정돼 있으면 토스 결제창으로 승인할 수 없다. 가짜 성공을 만들지 않는다.
        setNotice({ tone: 'danger', title: '결제창을 열 수 없어요', text: '서버의 결제 공급자가 토스 테스트 결제로 설정되지 않았어요. 관리자에게 문의해 주세요.' });
        payment.reload();
        return;
      }
      await openTossCardPayment(config.clientKey, id, prepared);
      // 정상이라면 토스가 복귀 주소로 이동시켜 여기까지 오지 않는다. 결과를 알 수 없으므로 서버 상태를 다시 읽는다.
      if (current()) payment.reload();
    } catch (error) {
      if (!current()) return;
      if (error instanceof TossWindowError) {
        setNotice(error.kind === 'cancel'
          ? { tone: 'info', title: '결제하지 않았어요', text: error.message }
          : { tone: 'warn', title: '결제가 완료되지 않았어요', text: error.message });
        payment.reload();
        return;
      }
      setNotice({ tone: 'danger', title: '결제를 시작하지 못했어요', text: paymentErrorMessage(error) });
      refreshAfterError(error);
    }
  });

  const cancel = async () => {
    let done = false;
    await run('cancel', async () => {
      setNotice(null);
      try {
        const next = await cancelMyPayment(id);
        if (!current()) return;
        payment.setData(next);
        done = true;
        if (next.state === 'REFUNDED') showToast('결제를 취소했어요. 테스트 환불이 완료됐어요.');
        else if (next.state === 'REFUND_PENDING') showToast('결제 취소를 요청했어요. 환불을 확인하고 있어요.');
        else if (!next.refundFailed) payment.reload();
        // 처리 중·취소 실패는 내 결제의 상태 안내가 서버 상태로 설명한다.
      } catch (error) {
        if (!current()) return;
        setNotice({ tone: 'danger', title: '결제를 취소하지 못했어요', text: paymentErrorMessage(error) });
        refreshAfterError(error);
      }
    });
    return done;
  };

  const sync = async (quiet: boolean) => {
    try {
      await syncPayments(id);
      if (!current()) return;
      payment.reload();
      onStale();
      if (!quiet) showToast('결제 상태를 다시 확인했어요');
    } catch (error) {
      if (!current()) return;
      if (!quiet || !(error instanceof ApiError && error.isNetworkError)) {
        setNotice({ tone: 'warn', title: '결제 상태를 확인하지 못했어요', text: paymentErrorMessage(error) });
      }
      refreshAfterError(error);
    }
  };

  const recheck = () => run('sync', () => {
    setNotice(null);
    return sync(false);
  });

  // 화면 진입 시 결과 미확정(승인 확인 중·환불 처리 중)이 보이면 한 번만 재동기화한다(D18, 폴링 없음).
  const state = data?.state;
  useEffect(() => {
    if (entrySynced.current || payment.loading || !session?.isCurrent()) return;
    if (state !== 'CONFIRMING' && state !== 'REFUND_PENDING') return;
    entrySynced.current = true;
    void run('sync', () => sync(true));
    // 상태가 처음 미확정으로 보일 때만 판단한다.
  }, [state, payment.loading, session]);

  return { busy, notice, pay, cancel, recheck, canPay };
}

/**
 * 새 결제 시도(A1)를 열 수 있는 결제 상태. 서버는 유효 결제(승인 확인 중·결제 완료·환불 처리 중·부분 환불)가 없으면 허용한다.
 * 결제한 적 없음(UNPAID)과 전액 환불 완료(REFUNDED, 주문 잠금 없음)가 그렇다. 모집 단계(구매 시작 전)는 따로 본다.
 */
const payableState = (data: MyPayment) => data.state === 'UNPAID' || (data.state === 'REFUNDED' && !data.orderLocked);

/** 참여자 결제 카드. 결제 필수 모집의 참여자에게만 보인다 */
export function MyPaymentSection({ r, payment, order, actions }: {
  r: RecruitmentDetail;
  payment: QueryState<MyPayment | null>;
  order: MyOrder | null | undefined;
  actions: MyPaymentActions;
}) {
  const [asking, setAsking] = useState(false);
  const { busy, notice } = actions;
  const data = payment.data;
  const status = r.status;
  const locked = Boolean(busy);

  if (payment.error && !data) {
    return (
      <Section title="내 결제" tone="private">
        <Callout tone="warn" icon="alert" title="결제 상태를 불러오지 못했어요"
          action={<Button size="sm" variant="secondary" onClick={payment.reload}>결제 상태 다시 조회</Button>}>
          {paymentErrorMessage(payment.error)}
        </Callout>
      </Section>
    );
  }
  if (!data) {
    return (
      <Section title="내 결제" tone="private">
        <p className={s.note} role="status">결제 상태를 확인하고 있어요.</p>
      </Section>
    );
  }
  if (!data.paymentRequired) return null;

  const label = paymentStateLabel(data.state, status, data.refundFailed);
  const before = beforePurchase(status);
  const requested = order?.purchase?.requestedAmount ?? null;
  const refundDue = data.amount !== null && requested !== null && afterConfirm(status) ? Math.max(0, data.amount - requested) : null;
  const expected = order?.expectedAmount ?? null;
  // 전액 환불 뒤 다시 결제할 때도 이전 결제 금액이 아니라 지금 주문의 결제 예정 금액을 보인다.
  const showExpected = payableState(data) && before;
  const outOfRange = showExpected && expected !== null && (expected < MIN_PAYMENT_AMOUNT || expected > MAX_PAYMENT_AMOUNT);
  const pending = data.state === 'CONFIRMING' || data.state === 'REFUND_PENDING';
  const finalAmount = !showExpected && data.amount !== null && data.refundedAmount > 0 && data.refundPendingAmount === 0 ? data.amount - data.refundedAmount : null;

  return (
    <Section title="내 결제" tone="private">
      <div className={s.headRow}>
        <StateTag tone={label.tone}>{label.text}</StateTag>
        <TestPaymentBadge />
      </div>

      <div className={s.stack}>
        {notice && <Callout tone={notice.tone} icon={notice.tone === 'success' ? 'check' : notice.tone === 'info' ? 'info' : 'alert'} title={notice.title}>{notice.text}</Callout>}

        {showExpected ? (
          <div className={s.stateBig}>
            <span>결제 예정 금액</span>
            <strong>{expected === null ? '–' : won(expected)}</strong>
          </div>
        ) : data.amount !== null && (
          <div className={s.stateBig}>
            <span>결제 금액</span>
            <strong>{won(data.amount)}</strong>
          </div>
        )}

        <AmountRows rows={[
          { label: '환불 완료', amount: data.refundedAmount > 0 ? data.refundedAmount : null },
          { label: '환불 처리 중', amount: data.refundPendingAmount > 0 ? data.refundPendingAmount : null },
          { label: '확정 요청 금액', amount: afterConfirm(status) && data.amount !== null ? requested : null },
          { label: data.refundFailed ? '환불하지 못한 차액' : '차액 환불 예정', amount: refundDue !== null && refundDue > 0 && data.refundedAmount < refundDue ? refundDue - data.refundedAmount : null },
          { label: '최종 부담 금액', amount: finalAmount, total: true },
        ]} />

        <PaymentGuide data={data} status={status} refundDue={refundDue} outOfRange={outOfRange} />

        {payment.error != null && (
          <Callout tone="warn" icon="alert" title="최신 결제 상태를 확인하지 못했어요">{paymentErrorMessage(payment.error)}</Callout>
        )}

        <div className={s.actions}>
          {actions.canPay && (
            <Button icon="check" disabled={locked} aria-busy={busy === 'pay'} onClick={() => void actions.pay()}>
              {busy === 'pay' ? '결제창을 여는 중…' : expected !== null ? `${won(expected)} 결제하기` : '결제하기'}
            </Button>
          )}
          {before && data.state === 'PAID' && (
            <Button variant="secondary" disabled={locked} onClick={() => setAsking(true)}>
              {data.refundFailed ? '결제 취소 다시 요청' : '결제 취소'}
            </Button>
          )}
          {(pending || data.refundFailed || payment.error != null) && (
            <Button variant="ghost" disabled={locked} aria-busy={busy === 'sync'} onClick={() => void actions.recheck()}>
              {busy === 'sync' ? '확인하는 중…' : '상태 다시 확인'}
            </Button>
          )}
        </div>
      </div>

      <Sheet open={asking && before && data.state === 'PAID'} onClose={() => { if (!locked) setAsking(false); }} title="결제를 취소할까요?"
        footer={<Button block size="lg" variant="danger" disabled={locked} aria-busy={busy === 'cancel'}
          onClick={() => void actions.cancel().then((ok) => { if (ok) setAsking(false); })}>
          {busy === 'cancel' ? '취소하는 중…' : `${won((data.amount ?? 0) - data.refundedAmount)} 결제 취소`}
        </Button>}>
        <div className={s.stack}>
          <TestPaymentBadge />
          <p className={s.note}>
            남은 결제 금액 전체를 테스트 환불해요. 일부만 취소할 수는 없어요. 환불이 확인돼야 주문 잠금이 풀려요.
          </p>
          <p className={s.note}>
            {status === 'OPEN'
              ? '취소가 끝나면 마감 전까지 주문을 바꾸거나 철회할 수 있어요. 다시 결제하지 않으면 구매 대상에서 제외돼요.'
              : '마감 후라 취소해도 주문은 바꿀 수 없고, 다시 결제하지 않으면 구매 대상에서 제외돼요.'}
          </p>
          {notice?.tone === 'danger' && <Callout tone="danger" icon="alert" title={notice.title}>{notice.text}</Callout>}
        </div>
      </Sheet>
    </Section>
  );
}

/** 상태별 안내. 서버가 준 상태와 모집 단계로만 문구를 고른다 */
function PaymentGuide({ data, status, refundDue, outOfRange }: { data: MyPayment; status: RecruitmentDetail['status']; refundDue: number | null; outOfRange: boolean }) {
  const before = beforePurchase(status);
  switch (data.state) {
    case 'UNPAID':
      if (before) {
        return (
          <Callout tone="warn" icon="clock" title="구매 시작 전까지 결제해 주세요">
            결제하지 않으면 담당자가 구매를 시작할 때 구매 대상에서 제외돼요. 마감돼도 자동으로 결제되지 않아요.
            {status === 'OPEN' && ' 결제한 뒤에는 주문을 바꿀 수 없으니 주문을 확인하고 결제해 주세요.'}
            {outOfRange && ` 테스트 결제는 ${won(MIN_PAYMENT_AMOUNT)}~${won(MAX_PAYMENT_AMOUNT)}만 할 수 있어요.`}
          </Callout>
        );
      }
      if (status === 'CANCELLED') return <Callout tone="muted" icon="info">결제하지 않은 모집이라 환불할 금액이 없어요.</Callout>;
      return <Callout tone="muted" icon="lock" title="결제 미완료로 구매에서 제외됐어요">주문 이력은 남지만 구매하지 않았어요. 요청 금액은 없어요.</Callout>;
    case 'CONFIRMING':
      return (
        <Callout tone="info" icon="clock" title="결제 승인을 확인하고 있어요">
          결과가 확인될 때까지 주문을 바꿀 수 없어요. 결제창을 다시 열지 말고 잠시 후 상태를 다시 확인해 주세요.
        </Callout>
      );
    case 'PAID':
      if (data.refundFailed) {
        return before
          ? <Callout tone="danger" icon="alert" title="결제 취소가 실패했어요">결제는 그대로 유지되고 구매 대상에 포함돼요. 다시 취소를 요청할 수 있어요.</Callout>
          : <Callout tone="danger" icon="alert" title="환불에 실패했어요">환불 처리를 확인하지 못했어요. 담당자에게 알려 주세요.</Callout>;
      }
      if (before) {
        return (
          <Callout tone="muted" icon="lock" title="결제한 주문은 바꿀 수 없어요">
            수정하거나 철회하려면 구매 시작 전에 결제를 취소해 주세요. 구매가 시작되면 결제를 취소할 수 없어요.
          </Callout>
        );
      }
      if (status === 'PURCHASING') return <Callout tone="info" icon="receipt">담당자가 구매하고 있어요. 실제 구매 금액이 결제 금액보다 적으면 확정할 때 차액을 환불해요.</Callout>;
      return null;
    case 'REFUND_PENDING':
      return before ? (
        <Callout tone="info" icon="clock" title="결제 취소를 처리하고 있어요">
          환불이 확인될 때까지 주문 잠금이 유지돼요. 잠시 후 상태를 다시 확인해 주세요.
        </Callout>
      ) : (
        <Callout tone="info" icon="clock" title="환불을 처리하고 있어요">
          {status === 'CANCELLED' ? '모집이 취소돼 결제 금액을 환불하고 있어요.' : '구매 확정 금액과의 차액을 환불하고 있어요.'} 잠시 후 상태를 다시 확인해 주세요.
        </Callout>
      );
    case 'PARTIALLY_REFUNDED':
      if (data.refundFailed) return <Callout tone="danger" icon="alert" title="환불 일부가 실패했어요">환불 처리를 확인하지 못했어요. 담당자에게 알려 주세요.</Callout>;
      return <Callout tone="success" icon="check" title="차액 환불이 완료됐어요">결제 금액에서 실제 구매 금액을 뺀 차액을 테스트 환불했어요.</Callout>;
    case 'REFUNDED':
      if (before) {
        return (
          <Callout tone="muted" icon="check" title="결제를 취소했어요">
            테스트 환불이 완료됐어요. {status === 'OPEN' ? '마감 전까지 주문을 바꾸거나 다시 결제할 수 있어요.' : '구매 시작 전까지 다시 결제할 수 있고, 다시 결제하지 않으면 구매 대상에서 제외돼요.'}
            {outOfRange && ` 테스트 결제는 ${won(MIN_PAYMENT_AMOUNT)}~${won(MAX_PAYMENT_AMOUNT)}만 할 수 있어요.`}
          </Callout>
        );
      }
      return (
        <Callout tone="success" icon="check" title="환불이 완료됐어요">
          {status === 'CANCELLED' ? '모집이 취소돼 결제 금액 전체를 테스트 환불했어요.' : refundDue !== null && refundDue === data.amount ? '구매한 음료가 없어 결제 금액 전체를 테스트 환불했어요.' : '결제 금액을 테스트 환불했어요.'}
        </Callout>
      );
    default:
      return null;
  }
}
