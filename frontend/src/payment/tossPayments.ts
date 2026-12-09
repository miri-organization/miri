/**
 * 토스페이먼츠 결제창(API 개별 연동, 카드) 연결. 설계서 10장, D11.
 *
 * - SDK는 결제하기를 누를 때 스크립트 태그(`https://js.tosspayments.com/v2/standard`)로 한 번만 불러온다. npm 의존성은 없다.
 * - 클라이언트 키는 `VITE_TOSS_CLIENT_KEY`(테스트 키 `test_ck_`만 허용), 공급자는 `VITE_PAYMENT_PROVIDER=toss`일 때만 연다.
 *   시크릿 키는 프론트엔드에 두지 않는다. 승인·환불은 백엔드 API가 한다.
 * - 회원 정보를 PG에 보내지 않는다(`customerKey: ANONYMOUS`, 서버가 만든 랜덤 `orderId`).
 * - 결제창 결과로 결제 성공을 판단하지 않는다. 성공 리다이렉트는 승인 API(A2)를 부르는 입구일 뿐이고,
 *   결과는 서버의 승인·조회 응답으로만 표시한다.
 * - 닫기·거절은 두 경로로 온다: PC 결제창은 `requestPayment`의 Promise reject(PoC: `USER_CANCEL`),
 *   리다이렉트 흐름은 failUrl(`code`, `message`). 둘 다 서버를 호출하지 않는다(설계서 8.5).
 */
import type { PreparedPayment } from '../api/payments';

const SDK_URL = 'https://js.tosspayments.com/v2/standard';
const SDK_TIMEOUT_MS = 15_000;

interface TossPaymentRequest {
  method: 'CARD';
  amount: { currency: 'KRW'; value: number };
  orderId: string;
  orderName: string;
  successUrl: string;
  failUrl: string;
  card: { useEscrow: boolean; flowMode: 'DEFAULT'; useCardPoint: boolean; useAppCardOnly: boolean };
}

interface TossPaymentWindow {
  requestPayment(request: TossPaymentRequest): Promise<unknown>;
}

interface TossPaymentsInstance {
  payment(options: { customerKey: string }): TossPaymentWindow;
}

interface TossPaymentsFactory {
  (clientKey: string): TossPaymentsInstance;
  ANONYMOUS: string;
}

declare global {
  interface Window {
    TossPayments?: TossPaymentsFactory;
  }
}

export type TossConfig =
  | { ready: true; clientKey: string }
  | { ready: false; reason: 'provider' | 'missing-key' | 'not-test-key' };

/** 결제창을 열 수 있는 설정인지. 키 값 자체는 화면·로그에 쓰지 않는다 */
export function tossConfig(): TossConfig {
  const provider = String(import.meta.env.VITE_PAYMENT_PROVIDER ?? '').trim().toLowerCase();
  const clientKey = String(import.meta.env.VITE_TOSS_CLIENT_KEY ?? '').trim();
  if (provider !== 'toss') return { ready: false, reason: 'provider' };
  if (!clientKey) return { ready: false, reason: 'missing-key' };
  // 라이브 키(live_ck_)나 위젯 키(test_gck_)는 쓰지 않는다(정책 1·11장, D11).
  if (!clientKey.startsWith('test_ck_')) return { ready: false, reason: 'not-test-key' };
  return { ready: true, clientKey };
}

export function tossConfigMessage(reason: Extract<TossConfig, { ready: false }>['reason']): string {
  switch (reason) {
    case 'provider':
      return '이 환경은 토스 테스트 결제창을 쓰도록 설정되지 않았어요(VITE_PAYMENT_PROVIDER). 관리자에게 문의해 주세요.';
    case 'missing-key':
      return '결제창 설정(VITE_TOSS_CLIENT_KEY)이 없어 결제창을 열 수 없어요. 관리자에게 문의해 주세요.';
    case 'not-test-key':
      return '테스트 클라이언트 키(test_ck_)만 사용할 수 있어요. 결제창 설정을 확인해 주세요.';
  }
}

let sdkLoading: Promise<TossPaymentsFactory> | null = null;

/** SDK 스크립트를 한 번만 불러온다. 이미 있으면 그대로 쓴다 */
export function loadTossSdk(): Promise<TossPaymentsFactory> {
  if (window.TossPayments) return Promise.resolve(window.TossPayments);
  if (sdkLoading) return sdkLoading;
  const loading = new Promise<TossPaymentsFactory>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = SDK_URL;
    script.async = true;
    const timer = window.setTimeout(() => fail(), SDK_TIMEOUT_MS);
    const fail = () => {
      window.clearTimeout(timer);
      script.remove();
      reject(new TossWindowError('failed', 'SDK_LOAD_FAILED', '결제창을 불러오지 못했어요. 네트워크를 확인하고 다시 시도해 주세요.'));
    };
    script.onload = () => {
      window.clearTimeout(timer);
      if (window.TossPayments) resolve(window.TossPayments);
      else fail();
    };
    script.onerror = fail;
    document.head.appendChild(script);
  });
  sdkLoading = loading;
  // 실패하면 다음 클릭에서 다시 시도한다.
  loading.catch(() => {
    if (sdkLoading === loading) sdkLoading = null;
  });
  return loading;
}

/** 결제창이 결제 없이 끝난 이유. `cancel`은 사용자가 닫음, `failed`는 거절·오류 */
export class TossWindowError extends Error {
  readonly kind: 'cancel' | 'failed';
  readonly code: string;

  constructor(kind: 'cancel' | 'failed', code: string, message: string) {
    super(message);
    this.name = 'TossWindowError';
    this.kind = kind;
    this.code = code;
  }
}

/** 사용자가 결제창을 닫았거나 결제를 취소한 코드(SDK reject, failUrl 공통) */
const USER_CANCEL_CODES = new Set(['USER_CANCEL', 'PAY_PROCESS_CANCELED']);

/** SDK reject나 failUrl의 `code`·`message`를 화면용 실패로 바꾼다. PG 메시지는 길이를 제한해 보여 준다 */
export function toWindowError(code: string | null | undefined, message: string | null | undefined): TossWindowError {
  const safeCode = (code ?? '').slice(0, 64) || 'UNKNOWN';
  if (USER_CANCEL_CODES.has(safeCode)) {
    return new TossWindowError('cancel', safeCode, '결제창을 닫아 결제하지 않았어요. 준비되면 다시 결제해 주세요.');
  }
  const detail = (message ?? '').replace(/\s+/g, ' ').trim().slice(0, 120);
  return new TossWindowError('failed', safeCode, detail ? `결제가 완료되지 않았어요. (${detail})` : '결제가 완료되지 않았어요. 다시 결제해 주세요.');
}

/** 결제 복귀 경로(설계서 10장). 토스가 successUrl에 paymentKey·orderId·amount를 붙인다 */
export function paymentReturnUrls(recruitmentId: number) {
  const origin = window.location.origin;
  return {
    successUrl: `${origin}/r/${recruitmentId}/pay/success`,
    failUrl: `${origin}/r/${recruitmentId}/pay/fail`,
  };
}

/**
 * 결제창을 연다. 정상이면 토스가 successUrl·failUrl로 페이지를 이동시키므로 이 Promise는 끝나지 않는다.
 * 결제창이 닫히거나 거절되면 `TossWindowError`로 끝난다.
 */
export async function openTossCardPayment(clientKey: string, recruitmentId: number, prepared: PreparedPayment): Promise<void> {
  const factory = await loadTossSdk();
  let paymentWindow: TossPaymentWindow;
  try {
    paymentWindow = factory(clientKey).payment({ customerKey: factory.ANONYMOUS });
  } catch (error) {
    throw toWindowError((error as { code?: string })?.code ?? 'SDK_INIT_FAILED', (error as { message?: string })?.message);
  }
  try {
    await paymentWindow.requestPayment({
      method: 'CARD',
      amount: { currency: 'KRW', value: prepared.amount },
      orderId: prepared.orderId,
      orderName: prepared.orderName,
      ...paymentReturnUrls(recruitmentId),
      card: { useEscrow: false, flowMode: 'DEFAULT', useCardPoint: false, useAppCardOnly: false },
    });
  } catch (error) {
    throw toWindowError((error as { code?: string })?.code, (error as { message?: string })?.message);
  }
}
