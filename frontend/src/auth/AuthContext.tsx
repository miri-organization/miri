/**
 * 로그인 상태. 회원 정보와 인증 확인 상태만 가진다(화면 데이터는 각 화면이 조회).
 *
 * - 앱 시작: `GET /api/members/me`로 restoring → authenticated / guest. 네트워크 실패는 error(재시도 가능)
 * - 로그인: 폼 로그인 성공 → 세션 ID가 바뀌므로 CSRF 토큰을 버리고 회원 정보를 다시 읽는다.
 * - 로그아웃: 204 후 회원과 토큰을 비운다. 다음 변경 요청에서 새 토큰을 받는다.
 * - 보호 API의 401은 만료로 처리한다. 탭으로 돌아오면 세션을 다시 확인해 만료·계정 전환을 반영한다.
 * - 상태가 바뀔 때마다 순번을 올려 이전 확인 요청의 늦은 응답이 화면을 덮지 못하게 한다.
 */
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { fetchMe, login as apiLogin, logout as apiLogout, type Member } from '../api/auth';
import { ApiError, clearCsrfToken, ensureCsrfToken, isAbortError, setAuthHooks } from '../api/client';
import { useToast } from '../components/toast';

export type AuthState =
  | { status: 'restoring' }
  | { status: 'authenticated'; member: Member }
  | { status: 'guest' }
  /** 서버에 연결하지 못해 로그인 여부를 확인하지 못함 */
  | { status: 'error' };

interface AuthContextValue {
  state: AuthState;
  member: Member | null;
  login: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  /** 로그인 상태를 다시 확인한다 */
  retry: () => void;
}

const AuthContext = createContext<AuthContextValue | null>(null);

/** 탭 복귀 시 세션을 다시 확인하는 최소 간격 */
const REVALIDATE_INTERVAL_MS = 30_000;

function memberIdOf(state: AuthState): number | null | undefined {
  if (state.status === 'authenticated') return state.member.memberId;
  if (state.status === 'guest') return null;
  return undefined; // 아직 모름
}

function sameMember(a: Member, b: Member) {
  return a.memberId === b.memberId && a.email === b.email && a.nickname === b.nickname && a.emailVerified === b.emailVerified;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const { showToast } = useToast();
  const [state, setState] = useState<AuthState>({ status: 'restoring' });
  const stateRef = useRef<AuthState>(state);
  const seq = useRef(0);
  const checkAbort = useRef<AbortController | null>(null);
  const lastChecked = useRef(0);

  const apply = useCallback((next: AuthState) => {
    stateRef.current = next;
    setState(next);
  }, []);

  /** 진행 중인 세션 확인을 무효화하고 새 순번을 받는다 */
  const begin = useCallback(() => {
    checkAbort.current?.abort();
    checkAbort.current = null;
    seq.current += 1;
    return seq.current;
  }, []);

  /** 서버가 알려 준 세션 회원을 반영한다. 계정이 바뀌었으면 토큰을 버리고 알린다. */
  const applyServerMember = useCallback(
    (me: Member | null) => {
      lastChecked.current = Date.now();
      const prev = stateRef.current;
      const prevId = memberIdOf(prev);
      const nextId = me ? me.memberId : null;
      if (prevId !== undefined && prevId !== nextId) {
        clearCsrfToken();
        showToast(nextId === null ? '로그인이 만료됐어요. 다시 로그인해 주세요.' : '로그인한 계정이 바뀌어 화면을 새로 고쳤어요.');
      }
      if (me === null) {
        if (prev.status !== 'guest') apply({ status: 'guest' });
      } else if (!(prev.status === 'authenticated' && sameMember(prev.member, me))) {
        apply({ status: 'authenticated', member: me });
      }
    },
    [apply, showToast],
  );

  const check = useCallback(
    async (mode: 'initial' | 'background') => {
      const id = begin();
      const controller = new AbortController();
      checkAbort.current = controller;
      if (mode === 'initial') apply({ status: 'restoring' });
      try {
        const me = await fetchMe(controller.signal);
        if (id === seq.current) applyServerMember(me);
      } catch (error) {
        if (isAbortError(error) || id !== seq.current) return;
        // 백그라운드 확인 실패는 현재 상태를 유지한다(다음 요청에서 다시 판단).
        if (mode === 'initial') apply({ status: 'error' });
      } finally {
        if (checkAbort.current === controller) checkAbort.current = null;
      }
    },
    [apply, applyServerMember, begin],
  );

  /** 보호 API의 401: 로그인 중이었다면 만료로 전환 */
  const expire = useCallback(() => {
    if (stateRef.current.status !== 'authenticated') return;
    begin();
    applyServerMember(null);
  }, [applyServerMember, begin]);

  const login = useCallback(
    async (email: string, password: string) => {
      await apiLogin(email, password);
      // 로그인 성공 시 서버가 세션 ID와 CSRF 토큰을 바꾼다. 이전 토큰을 버리고 새 세션 기준으로 다시 읽는다.
      const id = begin();
      clearCsrfToken();
      let me: Member | null;
      try {
        me = await fetchMe();
      } catch (error) {
        if (id === seq.current) apply({ status: 'error' });
        throw error;
      }
      if (id !== seq.current) return;
      if (!me) {
        apply({ status: 'guest' });
        throw new ApiError(401, 'UNAUTHENTICATED', '로그인 상태를 확인하지 못했어요. 다시 로그인해 주세요.');
      }
      lastChecked.current = Date.now();
      apply({ status: 'authenticated', member: me });
      // 다음 변경 요청을 위해 새 세션의 토큰을 미리 받는다. 실패하면 그 요청에서 다시 받는다.
      ensureCsrfToken().catch(() => undefined);
    },
    [apply, begin],
  );

  const logout = useCallback(async () => {
    const expected = memberIdOf(stateRef.current) ?? null;
    try {
      await apiLogout();
    } catch (error) {
      if (!(error instanceof ApiError && error.code === 'INVALID_CSRF_TOKEN')) throw error;
      // 토큰이 거부됨: 세션 만료 또는 다른 탭의 로그인·로그아웃. 같은 회원 세션일 때만 새 토큰으로 1회 다시 보낸다.
      clearCsrfToken();
      const me = await fetchMe();
      if (me && me.memberId === expected) {
        await apiLogout();
      } else if (me) {
        begin();
        applyServerMember(me);
        throw new ApiError(409, 'ACCOUNT_CHANGED', '다른 계정으로 로그인되어 있어 로그아웃하지 않았어요. 화면을 새로 고쳤어요.');
      }
      // me === null: 이미 세션이 끝났으므로 로그아웃된 상태로 정리한다.
    }
    begin();
    clearCsrfToken();
    lastChecked.current = Date.now();
    apply({ status: 'guest' });
  }, [apply, applyServerMember, begin]);

  const retry = useCallback(() => {
    void check('initial');
  }, [check]);

  // 공통 API 계층에 현재 회원 확인과 만료 처리를 연결한다.
  useEffect(() => {
    setAuthHooks({
      currentMemberId: () => memberIdOf(stateRef.current) ?? null,
      verifyMember: async (expected) => {
        const id = begin();
        let me: Member | null;
        try {
          me = await fetchMe();
        } catch {
          // 진행 중이던 복원을 중단했을 수 있으므로 확인 중 상태로 남기지 않는다.
          if (id === seq.current && stateRef.current.status === 'restoring') apply({ status: 'error' });
          return false;
        }
        if (id === seq.current) applyServerMember(me);
        return (me ? me.memberId : null) === expected;
      },
      onUnauthenticated: expire,
    });
    return () => setAuthHooks(null);
  }, [apply, applyServerMember, begin, expire]);

  // 새로고침·첫 진입 시 세션 복원
  useEffect(() => {
    void check('initial');
    return () => checkAbort.current?.abort();
  }, [check]);

  // 다른 탭에서 로그아웃·계정 전환했거나 세션이 만료됐는지 탭 복귀 때 확인한다.
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState !== 'visible') return;
      const status = stateRef.current.status;
      if (status === 'restoring' || Date.now() - lastChecked.current < REVALIDATE_INTERVAL_MS) return;
      void check(status === 'error' ? 'initial' : 'background');
    };
    document.addEventListener('visibilitychange', onVisible);
    return () => document.removeEventListener('visibilitychange', onVisible);
  }, [check]);

  const value = useMemo<AuthContextValue>(
    () => ({
      state,
      member: state.status === 'authenticated' ? state.member : null,
      login,
      logout,
      retry,
    }),
    [state, login, logout, retry],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used within AuthProvider');
  return ctx;
}

/**
 * 로그인 후 돌아갈 경로. 같은 출처의 앱 경로만 허용하고 인증 화면은 제외한다.
 * `//evil.example` 같은 다른 출처 주소는 버린다.
 */
export function safeNextPath(value: string | null | undefined): string | null {
  if (!value || !value.startsWith('/') || value.startsWith('//') || value.startsWith('/\\')) return null;
  try {
    const url = new URL(value, window.location.origin);
    if (url.origin !== window.location.origin) return null;
    if (url.pathname === '/login' || url.pathname === '/signup') return null;
    return `${url.pathname}${url.search}${url.hash}`;
  } catch {
    return null;
  }
}
