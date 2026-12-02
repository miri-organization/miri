/**
 * 공통 API 호출 계층.
 *
 * - 브라우저와 같은 출처의 `/api`를 호출한다. 로컬에서는 Vite 프록시가 Spring으로 전달한다.
 * - 세션 쿠키(HttpOnly `JSESSIONID`)는 브라우저가 관리하며 JS에서 읽거나 저장하지 않는다.
 * - 변경 요청(POST·PUT·PATCH·DELETE)에는 `GET /api/auth/csrf`로 받은 토큰을 헤더에 넣는다.
 *   토큰은 메모리에만 보관하고, 로그인·로그아웃으로 세션이 바뀌면 버린다.
 */

const API_BASE = '/api';

/** 서버의 `{code,message}` 오류 또는 클라이언트에서 판단한 실패 */
export class ApiError extends Error {
  /** HTTP 상태. 네트워크 실패는 0 */
  readonly status: number;
  /** 서버 오류 코드. 클라이언트 판단은 `NETWORK_ERROR`, `UNEXPECTED_RESPONSE` */
  readonly code: string;
  /** 429의 `Retry-After`(초). 없으면 null */
  readonly retryAfterSeconds: number | null;

  constructor(status: number, code: string, message: string, retryAfterSeconds: number | null = null) {
    super(message);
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
  return '요청을 처리하지 못했어요. 잠시 후 다시 시도해 주세요.';
}

// ── 인증 상태와의 연결 ─────────────────────────────
// 인증 상태는 AuthProvider가 가진다. 여기서는 필요한 순간에만 묻는다.
export interface AuthHooks {
  /** 현재 화면이 알고 있는 회원 ID. 비로그인은 null */
  currentMemberId(): number | null;
  /** 서버 세션이 기대한 회원과 같은지 확인한다. 다르면 인증 상태를 갱신하고 false */
  verifyMember(expected: number | null): Promise<boolean>;
  /** 보호 API가 401 `UNAUTHENTICATED`를 반환했을 때 */
  onUnauthenticated(): void;
}

let authHooks: AuthHooks | null = null;

export function setAuthHooks(hooks: AuthHooks | null) {
  authHooks = hooks;
}

// ── CSRF 토큰 ─────────────────────────────────────
interface CsrfToken {
  headerName: string;
  token: string;
}

let csrfToken: CsrfToken | null = null;
let csrfPending: Promise<CsrfToken> | null = null;
/** 토큰을 버릴 때마다 증가. 버리기 전에 시작한 발급 결과를 저장하지 않기 위해 쓴다. */
let csrfGeneration = 0;

/** 세션이 바뀌었거나 토큰이 거부됐을 때 호출한다. 다음 변경 요청에서 새로 발급받는다. */
export function clearCsrfToken() {
  csrfToken = null;
  csrfPending = null;
  csrfGeneration += 1;
}

/** 저장된 토큰을 돌려주고, 없으면 발급한다. 동시에 필요한 요청은 발급 1회를 공유한다. */
export function ensureCsrfToken(): Promise<CsrfToken> {
  if (csrfToken) return Promise.resolve(csrfToken);
  if (!csrfPending) {
    const generation = csrfGeneration;
    const pending = send<CsrfToken>('/auth/csrf', { method: 'GET' }).then(
      (token) => {
        if (generation === csrfGeneration) {
          csrfToken = token;
          csrfPending = null;
        }
        return token;
      },
      (error: unknown) => {
        if (generation === csrfGeneration) csrfPending = null;
        throw error;
      },
    );
    csrfPending = pending;
  }
  return csrfPending;
}

// ── 요청 ──────────────────────────────────────────
type Method = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

export interface RequestOptions {
  method?: Method;
  /** JSON 본문 */
  json?: unknown;
  /** 폼 본문(`application/x-www-form-urlencoded`). 로그인에만 쓴다. */
  form?: URLSearchParams;
  /** 쿼리 문자열 */
  query?: URLSearchParams;
  signal?: AbortSignal;
  /**
   * CSRF 토큰이 거부됐을 때 새 토큰으로 다시 보낼지.
   * - `same-member`(기본): 서버 세션이 요청 시작 때의 회원과 같을 때만 1회 재시도
   * - `always`: 인증 전제가 없는 요청(로그인 등). 새 토큰으로 1회 재시도
   * - `never`: 호출한 쪽에서 처리
   */
  csrfRetry?: 'same-member' | 'always' | 'never';
  /** 401 `UNAUTHENTICATED`를 인증 만료로 알릴지. 세션 확인 요청 자체는 false */
  reportUnauthenticated?: boolean;
}

export async function apiRequest<T>(path: string, options: RequestOptions = {}): Promise<T> {
  const method = options.method ?? 'GET';
  const mutating = method !== 'GET';
  const expectedMember = mutating ? (authHooks?.currentMemberId() ?? null) : null;

  try {
    return await sendWithCsrf<T>(path, options, mutating);
  } catch (error) {
    if (!(mutating && error instanceof ApiError && error.code === 'INVALID_CSRF_TOKEN')) throw error;
    clearCsrfToken();
    const policy = options.csrfRetry ?? 'same-member';
    if (policy === 'never') throw error;
    if (policy === 'same-member') {
      // 세션이 만료됐거나 다른 계정으로 바뀌었으면 자동으로 다시 보내지 않는다.
      const same = authHooks ? await authHooks.verifyMember(expectedMember) : false;
      if (!same) throw error;
    }
    options.signal?.throwIfAborted();
    return sendWithCsrf<T>(path, options, mutating);
  }
}

async function sendWithCsrf<T>(path: string, options: RequestOptions, mutating: boolean): Promise<T> {
  const headers: Record<string, string> = {};
  if (mutating) {
    const csrf = await ensureCsrfToken();
    options.signal?.throwIfAborted();
    headers[csrf.headerName] = csrf.token;
  }
  try {
    return await send<T>(path, options, headers);
  } catch (error) {
    if (
      error instanceof ApiError &&
      error.status === 401 &&
      error.code === 'UNAUTHENTICATED' &&
      options.reportUnauthenticated !== false
    ) {
      authHooks?.onUnauthenticated();
    }
    throw error;
  }
}

async function send<T>(path: string, options: RequestOptions, extraHeaders: Record<string, string> = {}): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json', ...extraHeaders };
  let body: BodyInit | undefined;
  if (options.json !== undefined) {
    headers['Content-Type'] = 'application/json';
    body = JSON.stringify(options.json);
  } else if (options.form) {
    // fetch가 Content-Type을 application/x-www-form-urlencoded;charset=UTF-8로 정한다.
    body = options.form;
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
    throw new ApiError(0, 'NETWORK_ERROR', '서버에 연결하지 못했어요. 네트워크 상태를 확인하고 다시 시도해 주세요.');
  }

  if (response.status === 204) return undefined as T;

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
  return new ApiError(status, 'UNEXPECTED_RESPONSE', '서버 응답을 확인하지 못했어요. 잠시 후 다시 시도해 주세요.');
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
