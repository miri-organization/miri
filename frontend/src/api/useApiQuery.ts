/** 화면 단위 조회 훅. fetch·React 기본 기능만 사용한다. */
import { useCallback, useEffect, useRef, useState } from 'react';
import { isAbortError } from './client';

export interface QueryState<T> {
  data: T | undefined;
  error: unknown;
  loading: boolean;
  /** 같은 조건으로 다시 읽는다 */
  reload: () => void;
  /** 변경 요청의 성공 응답을 바로 반영한다 */
  setData: (data: T) => void;
}

/**
 * `deps`가 바뀌면 이전 요청을 취소하고 다시 읽는다. 늦게 도착한 이전 응답은 버린다.
 * 접속자에 따라 응답이 달라지는 조회(예: viewerRole)는 deps에 회원 ID를 넣는다.
 */
export function useApiQuery<T>(load: (signal: AbortSignal) => Promise<T>, deps: readonly unknown[]): QueryState<T> {
  const [data, setData] = useState<T | undefined>(undefined);
  const [error, setError] = useState<unknown>(null);
  const [loading, setLoading] = useState(true);
  const [version, setVersion] = useState(0);
  const loadRef = useRef(load);
  loadRef.current = load;

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    loadRef.current(controller.signal).then(
      (result) => {
        if (controller.signal.aborted) return;
        setData(result);
        setLoading(false);
      },
      (reason: unknown) => {
        if (controller.signal.aborted || isAbortError(reason)) return;
        setError(reason);
        setLoading(false);
      },
    );
    return () => controller.abort();
  }, [...deps, version]);

  const reload = useCallback(() => setVersion((v) => v + 1), []);
  const set = useCallback((next: T) => {
    setData(next);
    setError(null);
  }, []);

  return { data, error, loading, reload, setData: set };
}

/** 현재 시각. `intervalMs`마다 다시 그린다(남은 시간 표시용) */
export function useNow(intervalMs = 30_000) {
  const [now, setNow] = useState(() => new Date());
  useEffect(() => {
    const timer = window.setInterval(() => setNow(new Date()), intervalMs);
    return () => window.clearInterval(timer);
  }, [intervalMs]);
  return now;
}

/** `at` 시각이 되면 한 번 `callback`을 부른다(마감 시각 경과 후 재조회용) */
export function useAt(at: string | null | undefined, callback: () => void) {
  const cb = useRef(callback);
  cb.current = callback;
  useEffect(() => {
    if (!at) return;
    const ms = new Date(at).getTime() - Date.now();
    if (ms < 0) return;
    // 서버 시각과의 작은 차이를 고려해 마감 직후 1초 뒤에 읽는다. setTimeout 최대값(약 24.8일) 안이다.
    const timer = window.setTimeout(() => cb.current(), Math.min(ms + 1000, 2_000_000_000));
    return () => window.clearTimeout(timer);
  }, [at]);
}
