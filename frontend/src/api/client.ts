/**
 * 공통 API 호출 계층.
 *
 * - 브라우저와 같은 출처의 `/api`를 호출한다. 로컬에서는 Vite 프록시가 Spring으로 전달한다.
 * - 세션 쿠키(HttpOnly `JSESSIONID`)는 브라우저가 관리하며 JS에서 읽거나 저장하지 않는다.
 * - 변경 요청(POST·PUT·PATCH·DELETE)에는 `GET /api/auth/csrf`로 받은 토큰을 헤더에 넣는다.
 *
 * ## 계정 경계
 *
 * 같은 브라우저의 다른 탭이 언제든 로그인·로그아웃할 수 있으므로, 화면이 알고 있는 회원과
 * 요청에 붙는 세션 쿠키가 다를 수 있다. 쿠키는 HttpOnly라 직접 확인할 수 없고, "회원 확인"과
 * "요청 전송" 사이에 세션이 바뀌는 경쟁(TOCTOU)은 확인을 몇 번 더 해도 사라지지 않는다.
 *
 * 그래서 CSRF 토큰을 계정 증명으로 사용한다. 서버(Spring Security)는 토큰을 세션에 저장하고
 * 로그인할 때마다 새 토큰으로 교체하며, 로그아웃·만료 시 세션과 함께 버린다. 즉 토큰은 발급된
 * 인증 구간에서만 통과하고, 그 구간이 끝나면 다시 통과하지 않는다.
 *
 * 1. 토큰을 먼저 받고, 응답을 받은 뒤 `/api/members/me`로 세션의 회원을 확인한다.
 *    - 확인한 회원이 같으면 토큰이 그 회원의 인증 구간에서 발급됐거나, 이미 끝난 구간의 토큰이라 거부된다.
 *    - 순서를 반대로 하면(확인 → 발급) 확인 뒤 바뀐 세션의 토큰을 원래 회원의 것으로 오인한다.
 * 2. 요청을 시작할 때의 회원·인증 세대(전제)와 토큰 소유자가 같을 때만 보낸다.
 *    보낸 뒤 세션이 바뀌었다면 서버가 403 `INVALID_CSRF_TOKEN`으로 거부한다.
 * 3. 403 `INVALID_CSRF_TOKEN`이면 1을 다시 거쳐 전제와 같은 회원일 때만 1회 다시 보낸다.
 * 4. 이전 인증 세대에서 시작한 요청의 응답(401, 회원 확인)은 현재 로그인 상태를 바꾸지 않는다.
 * 5. 회원별 API는 요청 단위로 서버 주체와 화면의 회원을 대조한다. CSRF가 적용되지 않는 조회에도 같은 경계를 적용한다.
 *
 * ## 변경 요청의 인증 관련 실패
 *
 * 계정 전환과 일반 CSRF 오류를 구분한다. 화면은 code로 분기한다.
 *
 * | code | 언제 | 서버 처리 | 로그인 상태 |
 * |---|---|---|---|
 * | `ACCOUNT_CHANGED` | 토큰 소유자가 요청을 시작한 회원과 다름(첫 전송 전, 또는 403 뒤 재확인), 이 탭에서 인증 세대가 바뀜 | 처리되지 않음(보내지 않았거나 거부됨) | 새 계정으로 갱신됨 |
 * | `UNAUTHENTICATED`(401) | 토큰 소유자가 비로그인(세션 만료·다른 탭 로그아웃), 또는 서버가 401 응답 | 처리되지 않음 | 비로그인으로 갱신됨 |
 * | `INVALID_CSRF_TOKEN`(403) | 같은 회원으로 확인한 새 토큰도 거부됨(일반 CSRF 오류. 확인과 전송 사이의 세션 변경 포함) | 처리되지 않음 | 세션을 다시 확인함 |
 *
 * 서버의 ACCOUNT_CHANGED(409)도 컨트롤러 실행 전에 거부된다. 성공 응답의 주체 헤더가 틀리거나 없으면
 * 처리 여부를 알 수 없으므로 데이터를 반영하거나 요청을 자동으로 다시 보내지 않는다.
 */
import type { Member } from './auth';

const API_BASE = '/api';

/** 서버의 `{code,message}` 오류 또는 클라이언트에서 판단한 실패 */
export class ApiError extends Error {
  /** HTTP 상태. 서버에 보내지 않은 실패는 0 */
  readonly status: number;
  /** 서버 오류 코드. 클라이언트 판단은 `NETWORK_ERROR`, `UNEXPECTED_RESPONSE`, `ACCOUNT_CHANGED` */
  readonly code: string;
  /** 429의 `Retry-After`(초). 없으면 null */
  readonly retryAfterSeconds: number | null;

  constructor(status: number, code: string, message: string, retryAfterSeconds: number | null = null, cause?: unknown) {
    super(message, cause === undefined ? undefined : { cause });
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
    this.retryAfterSeconds = retryAfterSeconds;
  }

  get isNetworkError() {
    return this.code === 'NETWORK_ERROR';
  }
}

export function isAbortError(error: unknown): boolean {
  return error instanceof DOMException && error.name === 'AbortError';
}

/** 화면에 보여 줄 문장. 서버 메시지가 있으면 그대로 쓴다. */
export function errorMessage(error: unknown): string {
  if (error instanceof ApiError) return error.message;
  return '요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.';
}

/** 다른 계정으로 바뀌어 요청이 처리되지 않았는지(위 표). 일반 CSRF 오류와 구분한다. */
export function isAccountChanged(error: unknown): error is ApiError {
  return error instanceof ApiError && error.code === 'ACCOUNT_CHANGED';
}

/** `rejected`: 서버가 이미 거부한 응답(403 뒤 재확인에서 계정이 바뀐 경우) */
function accountChanged(rejected?: ApiError) {
  return new ApiError(
    0,
    'ACCOUNT_CHANGED',
    '로그인한 계정이 바뀌어 요청을 처리하지 않았습니다. 화면을 확인하고 다시 시도해 주세요.',
    null,
    rejected,
  );
}

function sessionEnded(rejected?: ApiError) {
  return new ApiError(401, 'UNAUTHENTICATED', '로그인이 만료됐습니다. 다시 로그인해 주세요.', null, rejected);
}

// ── 인증 상태와의 연결 ─────────────────────────────
// 인증 상태는 AuthProvider가 가진다. 여기서는 필요한 순간에만 묻고 알린다.

/** 화면이 알고 있는 로그인 상태. 회원이 바뀔 때마다 generation이 증가한다. */
export interface AuthSnapshot {
  /** 비로그인 또는 확인 전은 null */
  memberId: number | null;
  generation: number;
}

export interface ConfirmedActor extends AuthSnapshot {
  isCurrent(): boolean;
}

export interface AuthHooks {
  snapshot(): AuthSnapshot;
  confirmedActor(): ConfirmedActor | null;
  onActorRejected(actor: ConfirmedActor, request: string, reason: 'mismatch' | 'unverified'): void;
  onActorVerified(actor: ConfirmedActor, request: string): void;
  /** 요청 당시의 세션 확인 순번과 인증 세대가 유효할 때만 CSRF 소유자·401을 반영한다. */
  sessionObserver(): ((member: Member | null) => void) | undefined;
  /** 세션을 다시 확인한다(같은 회원 재시도에도 토큰이 거부됐을 때) */
  revalidate(): void;
  /**
   * 화면을 가리지 않는 세션 확인(창 focus 복귀)이 진행 중이면 끝날 때 풀리는 Promise.
   * 변경 요청은 이 확인이 끝난 뒤 시작할 때의 회원·인증 세대가 그대로인지 보고 보낸다.
   */
  quietCheck(): Promise<void> | null;
}

let authHooks: AuthHooks | null = null;

export function setAuthHooks(hooks: AuthHooks | null) {
  authHooks = hooks;
}

function snapshot(): AuthSnapshot {
  return authHooks?.snapshot() ?? { memberId: null, generation: 0 };
}

// ── CSRF 토큰 ─────────────────────────────────────
export interface CsrfToken {
  headerName: string;
  token: string;
  /** 토큰을 발급한 세션의 회원. 비로그인은 null */
  ownerId: number | null;
}

let csrfToken: CsrfToken | null = null;
let csrfPending: Promise<CsrfToken> | null = null;
/** 토큰을 버릴 때마다 증가. 버리기 전에 시작한 발급 결과를 저장하지 않기 위해 쓴다. */
let csrfGeneration = 0;

export function hasPendingCsrf() {
  return csrfPending !== null;
}

/** 세션이 바뀌었거나 토큰이 거부됐을 때 호출한다. 다음 변경 요청에서 새로 발급받는다. */
export function clearCsrfToken() {
  csrfToken = null;
  csrfPending = null;
  csrfGeneration += 1;
}

/** 거부된 토큰이 아직 저장돼 있을 때만 버린다(그사이 다른 요청이 받은 새 토큰은 유지). */
function discardCsrfToken(rejected: CsrfToken) {
  if (csrfToken === rejected) clearCsrfToken();
}

/**
 * 저장된 토큰을 돌려주고, 없으면 발급한 뒤 소유 회원을 확인한다.
 * 동시에 필요한 요청은 발급 1회를 공유하며, 호출한 쪽이 `ownerId`를 자신의 전제와 비교한다.
 */
export function ensureCsrfToken(): Promise<CsrfToken> {
  if (csrfToken) return Promise.resolve(csrfToken);
  if (!csrfPending) {
    const generation = csrfGeneration;
    const observe = authHooks?.sessionObserver();
    const pending = (async () => {
      // 순서가 중요하다: 발급 응답을 받은 뒤에 회원을 확인한다(파일 상단 설명).
      const issued = await send<{ headerName: string; token: string }>('/auth/csrf', { method: 'GET' });
      // 발급 도중 새 세션 확인이 시작되면 이전 계정용 토큰과 소유자 응답을 모두 폐기한다.
      if (generation !== csrfGeneration) throw unverifiedActor();
      const owner = await sessionMember();
      if (generation !== csrfGeneration) throw unverifiedActor();
      observe?.(owner);
      const token: CsrfToken = { headerName: issued.headerName, token: issued.token, ownerId: owner ? owner.memberId : null };
      if (generation === csrfGeneration) csrfToken = token;
      return token;
    })().finally(() => {
      if (csrfPending === pending) csrfPending = null;
    });
    csrfPending = pending;
  }
  return csrfPending;
}

/** 현재 세션의 회원. 401 `UNAUTHENTICATED`는 null */
async function sessionMember(signal?: AbortSignal): Promise<Member | null> {
  try {
    return await send<Member>('/members/me', { method: 'GET', signal });
  } catch (error) {
    if (error instanceof ApiError && error.status === 401 && error.code === 'UNAUTHENTICATED') return null;
    throw error;
  }
}

// ── 요청 ──────────────────────────────────────────
type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

const EXPECTED_ACTOR = 'X-Miri-Expected-Actor';
const ACTUAL_ACTOR = 'X-Miri-Actor';

interface BoundRequest {
  actor: ConfirmedActor;
  expected: string;
  request: string;
}

/** 서버의 ActorBinding과 같은 적용 범위. 로그인·로그아웃·세션 확인·CSRF 발급은 별도 계약이다. */
function bindsActor(method: Method, path: string) {
  return path.startsWith('/recruitments/') || (method === 'POST' && path === '/recruitments')
    || (method === 'GET' && (path === '/members/me/recruitments' || path === '/members/me/contribution-points' || path === '/members/me/pickup-stats'))
    || (method === 'PATCH' && path === '/members/me/nickname');
}

function unverifiedActor(status = 0) {
  return new ApiError(status, 'UNVERIFIED_ACTOR', '요청을 처리한 계정을 확인하지 못했습니다. 로그인 상태와 변경 결과를 다시 확인해 주세요.');
}

function captureBoundRequest(method: Method, path: string): BoundRequest | undefined {
  if (!bindsActor(method, path)) return undefined;
  const actor = authHooks?.confirmedActor();
  if (!actor?.isCurrent()) throw unverifiedActor();
  const { memberId } = actor;
  const request = `${method} ${path}`;
  if (memberId !== null && (!Number.isSafeInteger(memberId) || memberId < 1)) {
    authHooks?.onActorRejected(actor, request, 'unverified');
    throw unverifiedActor();
  }
  return { actor, expected: memberId === null ? 'guest' : String(memberId), request };
}

export interface RequestOptions {
  method?: Method;
  /** JSON 본문 */
  json?: unknown;
  /** 폼 본문(`application/x-www-form-urlencoded`). 로그인에만 쓴다. */
  form?: URLSearchParams;
  /** 멀티파트 본문. 경계 문자열이 들어간 Content-Type은 fetch가 정한다(영수증 이미지 등록) */
  multipart?: FormData;
  /** 추가 요청 헤더(예: `Idempotency-Key`). 계정·CSRF 헤더는 덮어쓰지 않는다 */
  headers?: Record<string, string>;
  /** 성공 응답 본문 형식. `blob`은 이미지 등 JSON이 아닌 응답이며, 오류 응답은 그대로 JSON으로 읽는다 */
  responseType?: 'json' | 'blob';
  /** `Accept` 헤더. 기본은 JSON */
  accept?: string;
  /** 쿼리 문자열 */
  query?: URLSearchParams;
  signal?: AbortSignal;
  /**
   * 계정 전제가 없는 변경 요청(가입·로그인). 토큰 소유자를 확인하지 않고,
   * 토큰이 거부되면 새 토큰으로 1회 다시 보낸다. 기본은 false(요청을 시작한 회원으로만 전송).
   */
  anyAccount?: boolean;
  /** 401 `UNAUTHENTICATED`를 인증 만료로 알릴지. 세션 확인 요청 자체는 false */
  reportUnauthenticated?: boolean;
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET';
  const bound = captureBoundRequest(method, path);
  const premise = bound?.actor ?? snapshot();
  if (bound || (method !== 'GET' && !options.anyAccount)) await afterQuietCheck(premise, bound, options.signal);
  const observe = authHooks?.sessionObserver();
  try {
    const result = method === 'GET' ? await send<T>(path, options, {}, bound)
      : await sendMutation<T>(path, options, premise, bound);
    if (bound) requireCurrentActor(bound, options.signal);
    return result;
  } catch (error) {
    const current = !options.signal?.aborted && (bound?.actor.isCurrent() ?? true);
    if (current && bound && error instanceof ApiError) {
      if (error.code === 'ACCOUNT_CHANGED' && error.status !== 0) authHooks?.onActorRejected(bound.actor, bound.request, 'mismatch');
      if (error.code === 'UNVERIFIED_ACTOR') authHooks?.onActorRejected(bound.actor, bound.request, 'unverified');
    }
    if (
      error instanceof ApiError &&
      error.status === 401 &&
      error.code === 'UNAUTHENTICATED' &&
      current &&
      options.reportUnauthenticated !== false
    ) {
      observe?.(null);
    }
    throw error;
  }
}

async function sendMutation<T>(path: string, options: RequestOptions, premise: AuthSnapshot, bound?: BoundRequest): Promise<T> {
  // 최초 전송과 403 재시도 모두 마지막 대기 이후 계정을 대조하고, 추가 대기 없이 전송한다.
  const transmit = async (token: CsrfToken, rejected?: ApiError) => {
    if (!options.anyAccount) {
      const pending = authHooks?.quietCheck();
      if (pending) await pending;
      options.signal?.throwIfAborted();
      if (token.ownerId !== premise.memberId) throw token.ownerId === null ? sessionEnded(rejected) : accountChanged(rejected);
      const actor = bound?.actor ?? authHooks?.confirmedActor();
      if (!actor?.isCurrent() || actor.generation !== premise.generation || actor.memberId !== premise.memberId) {
        throw accountChanged(rejected);
      }
      if (token !== csrfToken || authHooks?.quietCheck()) throw unverifiedActor();
    }
    return send<T>(path, options, { [token.headerName]: token.token }, bound);
  };

  const first = await ensureCsrfToken();
  try {
    return await transmit(first);
  } catch (error) {
    if (!(error instanceof ApiError && error.code === 'INVALID_CSRF_TOKEN')) throw error;
    if (bound) requireCurrentActor(bound, options.signal);
    discardCsrfToken(first);
    // 거부 원인을 확인한다: 계정 전환이면 ACCOUNT_CHANGED, 세션 종료면 UNAUTHENTICATED로 바꾸고 다시 보내지 않는다.
    if (!options.anyAccount) await afterQuietCheck(premise, bound, options.signal);
    const retry = await ensureCsrfToken();
    try {
      return await transmit(retry, error);
    } catch (again) {
      if (again instanceof ApiError && again.code === 'INVALID_CSRF_TOKEN') {
        if (bound) requireCurrentActor(bound, options.signal);
        // 같은 회원으로 확인한 토큰도 거부됨: 확인과 전송 사이에 세션이 바뀐 경우. 더 보내지 않고 상태를 다시 확인한다.
        discardCsrfToken(retry);
        if (!options.anyAccount) authHooks?.revalidate();
      }
      throw again;
    }
  }
}

/** 회원별 조회·변경과 CSRF 재발급은 처음 요청한 계정이 여전히 확인된 경우에만 진행한다. */
async function afterQuietCheck(premise: AuthSnapshot, bound: BoundRequest | undefined, signal?: AbortSignal) {
  const pending = authHooks?.quietCheck();
  if (pending) await pending;
  signal?.throwIfAborted();
  if (snapshot().generation !== premise.generation) throw accountChanged();
  const actor = bound?.actor ?? authHooks?.confirmedActor();
  if (!actor?.isCurrent()) throw unverifiedActor();
}

function requireCurrentActor(bound: BoundRequest, signal?: AbortSignal) {
  signal?.throwIfAborted();
  if (!bound.actor.isCurrent()) throw accountChanged();
}

async function send<T>(path: string, options: RequestOptions, extraHeaders: Record<string, string> = {}, bound?: BoundRequest): Promise<T> {
  const headers: Record<string, string> = { ...options.headers, Accept: options.accept ?? 'application/json', ...extraHeaders };
  if (bound) {
    requireCurrentActor(bound, options.signal);
    headers[EXPECTED_ACTOR] = bound.expected;
  }
  let body: BodyInit | undefined;
  if (options.json !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(options.json);
  } else if (options.form) {
    // fetch가 Content-Type을 application/x-www-form-urlencoded;charset=UTF-8로 정한다.
    body = options.form;
  } else if (options.multipart) {
    body = options.multipart;
  }
  const query = options.query?.toString();
  const url = `${API_BASE}${path}${query ? `?${query}` : ''}`;

  let response: Response;
  try {
    response = await fetch(url, {
      method: options.method ?? 'GET',
      headers,
      body,
      credentials: 'same-origin',
      signal: options.signal,
    });
  } catch (error) {
    if (isAbortError(error)) throw error;
    throw new ApiError(0, 'NETWORK_ERROR', '서버에 연결하지 못했습니다. 네트워크 상태를 확인하고 다시 시도해 주세요.');
  }

  if (bound) {
    requireCurrentActor(bound, options.signal);
    const actual = response.headers.get(ACTUAL_ACTOR);
    if (response.ok && actual === null) throw unverifiedActor(response.status);
    if (actual !== null && actual !== bound.expected) {
      throw new ApiError(response.status, 'ACCOUNT_CHANGED',
        '요청을 처리한 계정이 다릅니다. 로그인 상태와 변경 결과를 다시 확인해 주세요.');
    }
    if (actual !== null) authHooks?.onActorVerified(bound.actor, bound.request);
  }

  if (response.status === 204) return undefined as T;
  if (response.ok && options.responseType === 'blob') {
    try {
      return (await response.blob()) as T;
    } catch (error) {
      if (isAbortError(error)) throw error;
      throw unexpectedResponse(response.status);
    }
  }

  const isJson = (response.headers.get('Content-Type') ?? '').includes('application/json');
  let data: unknown = null;
  if (isJson) {
    try {
      data = await response.json();
    } catch (error) {
      if (isAbortError(error)) throw error;
      data = null;
    }
  }

  if (response.ok) {
    if (!isJson || data === null) throw unexpectedResponse(response.status);
    return data as T;
  }

  if (isServerError(data)) {
    throw new ApiError(response.status, data.code, data.message, parseRetryAfter(response.headers.get('Retry-After')));
  }
  // JSON 오류가 아닌 응답: 프록시 연결 실패(백엔드 미실행), 게이트웨이 오류 등
  throw unexpectedResponse(response.status);
}

function unexpectedResponse(status: number) {
  return new ApiError(status, 'UNEXPECTED_RESPONSE', '서버 응답을 확인하지 못했습니다. 잠시 후 다시 시도해 주세요.');
}

function isServerError(data: unknown): data is { code: string; message: string } {
  return (
    typeof data === 'object' &&
    data !== null &&
    typeof (data as { code?: unknown }).code === 'string' &&
    typeof (data as { message?: unknown }).message === 'string'
  );
}

function parseRetryAfter(value: string | null): number | null {
  if (!value) return null;
  const seconds = Number.parseInt(value, 10);
  return Number.isFinite(seconds) && seconds >= 0 ? seconds : null;
}
