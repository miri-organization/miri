/**
 * 토스 결제창 복귀 경로(설계서 10장). 결제 관리 화면이 아니라 리다이렉트를 받아 모집 상세로 돌려보내는 입구다.
 *
 * - `/r/:id/pay/success?paymentKey&orderId&amount`: 승인 API(A2)를 한 번 부르고, 서버가 답하면 모집 상세로 바꿔 이동한다
 *   (history를 replace해 새로고침·뒤로 가기로 복귀 주소를 다시 열지 않는다). 결제 성공은 A2 응답 상태로만 판단한다.
 * - 승인 응답을 받지 못하면(네트워크·5xx) 자동으로 다시 보내지 않고, "승인 다시 요청"과 "상태 확인"을 고르게 한다.
 *   같은 시도의 재요청은 서버가 같은 멱등키로 처리하므로 이중 승인이 생기지 않는다(설계서 9.5.3).
 * - `/r/:id/pay/fail?code&message`: 서버 호출 없이 안내와 함께 모집 상세로 돌려보낸다(설계서 8.5).
 * - 회원별 요청이므로 인증 세대가 바뀌면 화면을 새로 시작한다. 다른 계정이면 서버가 404 `PAYMENT_NOT_FOUND`로 거부한다.
 */
import { useEffect, useRef, useState, type ReactNode } from 'react';
import { useNavigate, useParams, useSearchParams } from 'react-router';
import { isAbortError } from '../api/client';
import { confirmPayment, isOutcomeUnknown, paymentErrorMessage, type MyPayment } from '../api/payments';
import { parseRecruitmentId } from '../api/recruitments';
import { useAuth } from '../auth/AuthContext';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { useToast } from '../components/toast';
import { Button } from '../components/ui';
import { won } from '../domain/format';
import type { PayNotice } from '../payment/MyPayment';
import { TestPaymentBadge } from '../payment/PaymentParts';
import { toWindowError } from '../payment/tossPayments';
import { NotFoundPage } from './NotFoundPage';
import L from './layout.module.css';
import s from '../payment/payment.module.css';

/** 모집 상세로 넘기는 일회성 안내(history state). 상세가 읽은 뒤 지운다 */
export interface PayReturnState {
  payNotice?: PayNotice;
}

/** 같은 복귀(회원·시도·결제 키)의 승인 요청을 하나로 묶는다(개발 모드 이중 실행, 빠른 재렌더) */
const confirmRuns = new Map<string, Promise<MyPayment>>();

const PAYMENT_KEY = /^[\x21-\x7E]{1,200}$/;
const ORDER_ID = /^[A-Za-z0-9_=-]{6,64}$/;
const AMOUNT = /^[1-9]\d{0,6}$/;

export function PaymentSuccessPage() {
  const { id: param } = useParams();
  const { generation } = useAuth();
  const id = parseRecruitmentId(param);
  if (id === null) return <NotFoundPage />;
  return <SuccessView key={`${id}-${generation}`} id={id} />;
}

type View = { kind: 'confirming' } | { kind: 'unknown'; error: unknown } | { kind: 'invalid' };

function SuccessView({ id }: { id: number }) {
  const [params] = useSearchParams();
  const { session } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();
  const paymentKey = params.get('paymentKey') ?? '';
  const orderId = params.get('orderId') ?? '';
  const amountText = params.get('amount') ?? '';
  const valid = PAYMENT_KEY.test(paymentKey) && ORDER_ID.test(orderId) && AMOUNT.test(amountText);
  const [view, setView] = useState<View>(valid ? { kind: 'confirming' } : { kind: 'invalid' });
  const [attempt, setAttempt] = useState(0);
  const done = useRef(false);

  useEffect(() => {
    if (!valid || !session?.isCurrent() || done.current) return;
    let active = true;
    const key = `${session.memberId}:${orderId}:${paymentKey}`;
    let run = confirmRuns.get(key);
    if (!run) {
      run = confirmPayment(id, orderId, paymentKey, Number(amountText));
      confirmRuns.set(key, run);
    }
    const back = (state: PayReturnState) => {
      done.current = true;
      navigate(`/r/${id}`, { replace: true, state });
    };
    run.then(
      (result) => {
        if (!active || !session.isCurrent()) return;
        if (result.state === 'PAID') {
          showToast(result.amount !== null ? `${won(result.amount)} 테스트 결제를 완료했어요` : '테스트 결제를 완료했어요');
          back({});
        } else {
          // CONFIRMING 등은 상세의 내 결제 안내가 서버 상태로 설명한다.
          back({});
        }
      },
      (error: unknown) => {
        if (!active || !session.isCurrent() || isAbortError(error)) return;
        if (isOutcomeUnknown(error)) {
          // 처리 여부를 모르는 실패: 다시 보낼지는 사용자가 정한다.
          confirmRuns.delete(key);
          setView({ kind: 'unknown', error });
          return;
        }
        back({ payNotice: { tone: 'danger', title: '결제가 승인되지 않았어요', text: paymentErrorMessage(error) } });
      },
    );
    return () => { active = false; };
  }, [attempt, session, valid, id, orderId, paymentKey, amountText, navigate, showToast]);

  const header = <MobileHeader back={`/r/${id}`} title="결제 확인" />;
  if (view.kind === 'invalid') {
    return <>{header}<ReturnBox icon="alert" title="결제 복귀 정보가 올바르지 않아요"
      text="결제를 승인하지 않았어요. 모집 상세에서 결제 상태를 확인해 주세요."
      actions={<Button to={`/r/${id}`} variant="secondary">모집 상세로</Button>} /></>;
  }
  if (view.kind === 'unknown') {
    return <>{header}<ReturnBox icon="alert" title="결제 승인 결과를 확인하지 못했어요"
      text={`${paymentErrorMessage(view.error)} 결제창에서 결제했다면 승인을 다시 요청해도 중복 결제되지 않아요.`}
      actions={<>
        <Button onClick={() => { setView({ kind: 'confirming' }); setAttempt((n) => n + 1); }}>승인 다시 요청</Button>
        <Button variant="secondary" to={`/r/${id}`}>모집 상세에서 상태 확인</Button>
      </>} /></>;
  }
  return <>{header}<ReturnBox icon="clock" title="결제 승인을 확인하고 있어요" text="창을 닫거나 새로고침하지 말고 잠시 기다려 주세요." busy /></>;
}

export function PaymentFailPage() {
  const { id: param } = useParams();
  const [params] = useSearchParams();
  const navigate = useNavigate();
  const id = parseRecruitmentId(param);
  const code = params.get('code');
  const message = params.get('message');

  useEffect(() => {
    if (id === null) return;
    const failure = toWindowError(code, message);
    const payNotice: PayNotice = failure.kind === 'cancel'
      ? { tone: 'info', title: '결제하지 않았어요', text: failure.message }
      : { tone: 'warn', title: '결제가 완료되지 않았어요', text: failure.message };
    navigate(`/r/${id}`, { replace: true, state: { payNotice } satisfies PayReturnState });
  }, [id, code, message, navigate]);

  if (id === null) return <NotFoundPage />;
  return <><MobileHeader back={`/r/${id}`} title="결제 확인" /><ReturnBox icon="clock" title="결제 결과를 확인하고 있어요" busy /></>;
}

function ReturnBox({ icon, title, text, actions, busy }: { icon: 'alert' | 'clock'; title: string; text?: string; actions?: ReactNode; busy?: boolean }) {
  return (
    <div className={`${L.page} ${L.narrow}`}>
      <div className={s.returnBox} role={busy ? 'status' : undefined} aria-busy={busy}>
        <Icon name={icon} size={28} />
        <h2>{title}</h2>
        {text && <p>{text}</p>}
        <TestPaymentBadge />
        {actions && <div className={s.returnActions}>{actions}</div>}
      </div>
    </div>
  );
}
