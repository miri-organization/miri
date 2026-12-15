/** 화면 단위 조회 훅. fetch·React 기본 기능만 사용한다. 이후 화면(F-4~F-6)도 같은 훅을 쓴다. */
import { useCallback, useEffect, useRef, useState } from 'react';
import { useAuth, type ConfirmedSession } from '../auth/AuthContext';
import { isAbortError } from './client';

export interface QueryState<T> {
  data: T | undefined;
  error: unknown;
  loading: boolean;
  /** 같은 조건으로 다시 읽는다 */
  reload: () => void;
  /**
   * 변경 요청의 성공 응답을 바로 반영한다. 그보다 먼저 시작한 조회의 응답은 버린다
   * (변경 전에 출발한 조회가 늦게 도착해 최신 결과를 덮지 못하게).
   */
  setData: (data: T) => void;
}

export interface QueryOptions {
  /** 회원별 조회는 확인된 세션을 전달한다. null이면 조회와 응답 표시를 보류한다. */
  session?: ConfirmedSession | null;
  /** 인증·역할이 확인된 화면에서만 조회한다 */
  enabled?: boolean;
  /** 탭으로 돌아오면 다시 읽는다(다른 사람·다른 탭의 변경 반영) */
  refetchOnVisible?: boolean;
}

/**
 * `deps`가 바뀌면 이전 요청을 취소하고 다시 읽는다.
 * 화면에 반영하는 응답은 "가장 최근에 시작한 조회"와 "그 뒤의 변경 결과"뿐이다.
 * 접속자별 응답은 session으로 묶고 지난 세션에서 시작한 응답을 버린다.
 */
export function useApiQuery<T>(
  load: (signal: AbortSignal) => Promise<T>,
  deps: readonly unknown[],
  options: QueryOptions = {},
): QueryState<T> {
  const { session } = options;
  const auth = useAuth();
  const quietCheckRef = useRef(auth.quietCheck);
  quietCheckRef.current = auth.quietCheck;
  const enabled = session !== null && (options.enabled ?? true);
  const [result, setResult] = useState<{ session: typeof session; deps: readonly unknown[]; data?: T; error: unknown }>();
  const [loading, setLoading] = useState(true);
  const [version, setVersion] = useState(0);
  const loadRef = useRef(load);
  loadRef.current = load;
  const depsRef = useRef(deps);
  depsRef.current = deps;
  /** 반영할 수 있는 응답의 세대. 새 조회를 시작하거나 변경 결과를 반영할 때마다 올린다. */
  const epoch = useRef(0);
  const inFlight = useRef<AbortController | null>(null);

  useEffect(() => {
    if (!enabled) {
      // 결과는 지우지 않는다. 표시 여부는 아래 sameActor·deps 비교가 정한다
      // (탭 복귀 확인·상위 조회 재조회 동안 화면이 비었다가 다시 그려지며 스크롤이 초기화되지 않게).
      setLoading(true);
      return;
    }
    const controller = new AbortController();
    inFlight.current = controller;
    const mine = ++epoch.current;
    const current = () => !controller.signal.aborted && mine === epoch.current && (session?.isCurrent() ?? true);
    if (!current()) return () => controller.abort();
    setLoading(true);
    setResult((prev) => prev && sameActor(prev.session, session) ? { ...prev, error: null } : undefined);
    // 창 focus 복귀 확인(화면을 가리지 않는 확인) 중이면 회원별 조회는 확인이 끝난 뒤 보낸다.
    // 그사이 계정이 바뀌었으면 세션이 현재가 아니므로 보내지 않는다(이전 계정 전제로 조회하지 않음).
    const waiting = session ? quietCheckRef.current() : null;
    const started = waiting
      ? waiting.then(() => {
        if (!current()) throw new DOMException('세션 확인 뒤 현재 조회가 아님', 'AbortError');
        return loadRef.current(controller.signal);
      })
      : loadRef.current(controller.signal);
    started.then(
      (result) => {
        if (!current()) return;
        setResult({ session, deps, data: result, error: null });
        setLoading(false);
      },
      (reason: unknown) => {
        if (!current() || isAbortError(reason)) return;
        setResult((prev) => ({ session, deps, data: prev && sameActor(prev.session, session) ? prev.data : undefined, error: reason }));
        setLoading(false);
      },
    );
    return () => controller.abort();
  }, [...deps, enabled, session, version]);

  const reload = useCallback(() => {
    if (session === null || (session && !session.isCurrent())) return;
    epoch.current += 1;
    inFlight.current?.abort();
    setLoading(true);
    setVersion((v) => v + 1);
  }, [session]);
  const set = useCallback((next: T) => {
    if (session === null || (session && !session.isCurrent())) return;
    epoch.current += 1;
    inFlight.current?.abort();
    setResult({ session, deps: depsRef.current, data: next, error: null });
    setLoading(false);
  }, [session]);

  useOnVisible(enabled && options.refetchOnVisible ? reload : undefined);

  // 같은 회원·같은 인증 세대에서 받은 결과면 보여 준다. 계정이 바뀌면 세대가 달라져 숨긴다.
  // 세션 확인 중(session === null)에는 탭 복귀 확인일 때만 마지막 화면을 유지한다.
  const holding = session === null && auth.holdingDisplay && (auth.state.status === 'authenticated' || auth.state.status === 'guest');
  const actorOk = !result ? false
    : session === null ? holding && result.session != null && result.session.generation === auth.generation
      && result.session.memberId === (auth.member?.memberId ?? null)
    : sameActor(result.session, session) && (session?.isCurrent() ?? true);
  const visible = actorOk && (enabled || sameDeps(result!.deps, deps)) ? result : undefined;
  return { data: visible?.data, error: visible?.error ?? null, loading: holding || (enabled && (loading || (session !== undefined && !visible))), reload, setData: set };
}

/** 같은 회원·같은 인증 세대의 조회 범위인지. 탭 복귀 확인 뒤에는 세션 객체만 바뀌고 회원·세대는 같다. */
function sameActor(a: ConfirmedSession | null | undefined, b: ConfirmedSession | null | undefined) {
  if (a === b) return true;
  return a != null && b != null && a.memberId === b.memberId && a.generation === b.generation;
}

function sameDeps(a: readonly unknown[], b: readonly unknown[]) {
  return a.length === b.length && a.every((v, i) => Object.is(v, b[i]));
}

/** 탭이 다시 보이면(다른 탭에서 돌아오거나 창이 앞으로 오면) `callback`을 부른다. 연달아 오는 이벤트는 한 번으로 묶는다. */
export function useOnVisible(callback: (() => void) | undefined) {
  const cb = useRef(callback);
  cb.current = callback;
  const enabled = callback !== undefined;
  useEffect(() => {
    if (!enabled) return;
    // 묶음 판단은 단조 시계(performance.now)로 한다. 벽시계(Date)가 바뀌거나 멈춰도 다음 복귀를 놓치지 않는다.
    let last = -Infinity;
    const fire = () => {
      if (document.visibilityState !== 'visible' || performance.now() - last < 1000) return;
      last = performance.now();
      cb.current?.();
    };
    document.addEventListener('visibilitychange', fire);
    window.addEventListener('focus', fire);
    return () => {
      document.removeEventListener('visibilitychange', fire);
      window.removeEventListener('focus', fire);
    };
  }, [enabled]);
}

/** 현재 시각. 남은 시간과 마감 경계에서 화면을 갱신한다. */
export function useNow(intervalMs = 30_000, updateAt?: string | null) {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const refresh = () => setNow(new Date());
    const timer = window.setInterval(refresh, intervalMs);
    const wait = updateAt ? Date.parse(updateAt) - Date.now() : 0;
    const boundary = wait > 0 ? window.setTimeout(refresh, wait) : undefined;
    return () => {
      window.clearInterval(timer);
      window.clearTimeout(boundary);
    };
  }, [intervalMs, updateAt]);
  return updateAt ? new Date() : now;
}

/** 이미 지난 시각에 대해 다시 확인하는 최대 횟수 */
const PAST_RETRIES = 2;

/**
 * `at` 시각이 지나면 `callback`을 부른다(마감 시각 경과 후 재조회용). `trigger`가 바뀔 때마다(새 응답) 다시 판단한다.
 * - 앞으로의 시각: 그 시각 1초 뒤에 한 번
 * - 이미 지난 시각(마감 전에 출발한 응답이 늦게 도착한 경우 등): 1초, 2초 뒤에 최대 2번까지만 다시 확인해
 *   서버 시각 차이로 계속 OPEN이 와도 무한히 다시 읽지 않는다.
 */
export function useAt(at: string | null | undefined, callback: () => void, trigger?: unknown) {
  const cb = useRef(callback);
  cb.current = callback;
  const attempts = useRef(new Map<string, number>());
  useEffect(() => {
    if (!at) return;
    const ms = new Date(at).getTime() - Date.now();
    let wait: number;
    let fire = () => cb.current();
    if (ms >= 0) {
      // 서버 시각과의 작은 차이를 고려해 1초 뒤에 읽는다. setTimeout 최대값(약 24.8일) 안이다.
      wait = Math.min(ms + 1000, 2_000_000_000);
    } else {
      const n = attempts.current.get(at) ?? 0;
      if (n >= PAST_RETRIES) return;
      wait = 1000 * (n + 1);
      // 실제로 다시 읽을 때만 센다(예약만 되고 취소된 경우는 세지 않음).
      fire = () => {
        attempts.current.set(at, n + 1);
        cb.current();
      };
    }
    const timer = window.setTimeout(fire, wait);
    return () => window.clearTimeout(timer);
  }, [at, trigger]);
}
