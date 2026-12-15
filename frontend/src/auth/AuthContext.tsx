/**
 * 로그인 상태. 회원 정보와 인증 확인 상태만 가진다(화면 데이터는 각 화면이 조회).
 *
 * - 앱 시작: `GET /api/members/me`로 restoring → authenticated / guest. 네트워크 실패는 error(재시도 가능)
 * - 로그인: 폼 로그인 성공 → 세션 ID와 CSRF 토큰이 바뀌므로 토큰을 버리고 회원 정보를 다시 읽는다.
 *   로그인 응답의 회원과 다시 읽은 회원이 다르면 성공으로 처리하지 않는다.
 * - 로그아웃: 로그아웃을 시작한 회원의 세션일 때만 보낸다(공통 API 계층이 토큰 소유자로 확인). 204 후 회원과 토큰을 비운다.
 * - 회원이 바뀔 때마다 인증 세대(generation)를 올린다. 이전 세대에서 시작한 요청의 응답(401, 세션 확인)은
 *   현재 상태를 바꾸지 않는다. 탭으로 돌아오면 세션을 다시 확인해 만료·계정 전환을 반영한다.
 * - 탭 복귀 확인은 두 가지다.
 *   - 문서가 숨었다가 다시 보일 때(visibilitychange): 숨는 순간부터 확인이 끝날 때까지 회원 화면을 가린다.
 *   - 문서가 계속 보이는 채로 창 focus만 돌아올 때: 화면은 그동안에도 보였으므로 가리지 않고 뒤에서 확인한다
 *     (quiet). 확인이 끝날 때까지 변경 요청과 회원별 조회는 공통 API 계층·useApiQuery가 기다리게 하고,
 *     계정이 바뀌었으면 인증 세대를 올려 이전 계정 화면을 버린다. CSRF 발급·소유자 확인과 겹치면 화면을 가린다.
 * - 확인 실패는 둘로 나눈다.
 *   - 서버가 답하지 못한 일시적 실패(통신 끊김, 5xx): 로그인 여부를 모르는 것뿐이므로 화면을 내리지 않는다.
 *     회원 화면을 가리고 요청을 막은 채 자동으로 다시 확인한다(unreachable). 같은 회원이면 그 자리에서 이어진다.
 *   - 실제 만료(401)·계정 변경: 인증 세대를 올려 이전 화면을 버린다. 그 밖의 응답은 확인 실패 화면으로 간다.
 */
import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { fetchMe, login as apiLogin, logout as apiLogout, type Member } from '../api/auth';
import { ApiError, clearCsrfToken, ensureCsrfToken, hasPendingCsrf, isAbortError, isAccountChanged, setAuthHooks, type ConfirmedActor } from '../api/client';
import { useToast } from '../components/toast';

export type AuthState =
  | { status: 'restoring' }
  | { status: 'authenticated'; member: Member }
  | { status: 'guest' }
  /** 현재 세션의 로그인 여부를 확인하지 못함 */
  | { status: 'error' };

/** 회원·인증 세대와 가장 최근 탭 복귀 확인에 묶인 조회 범위. */
export type ConfirmedSession = ConfirmedActor;

interface AuthContextValue {
  state: AuthState;
  member: Member | null;
  generation: number;
  session: ConfirmedSession | null;
  login: (email: string, password: string) => Promise<void>;
  logout: () => Promise<void>;
  /** 로그인 상태를 다시 확인한다(확인 중 화면 표시) */
  retry: () => void;
  /** 공개 상세와 세션 확인 결과가 계속 어긋나면 현재 인증을 보류한다. */
  markUnverified: (observed: AuthState) => void;
  /**
   * 화면을 유지한 채 서버 세션을 다시 확인한다. 회원이 바뀌었으면(만료·다른 탭 전환) 상태를 갱신하고 true.
   * 서버 재시작·만료 뒤 공개 화면의 응답(viewerRole)과 셸이 어긋날 때, 보호 화면에 들어올 때 쓴다.
   */
  revalidate: () => Promise<boolean>;
  /** 권한이 달라졌을 수 있을 때 회원별 화면을 가리고 세션을 다시 확인한다. */
  verifySession: () => void;
  /**
   * 세션 확인 중 마지막 화면 상태를 유지한다(스크롤·입력 보존).
   * 회원 정보는 가리고 변경 요청은 확인이 끝날 때까지 차단한다.
   */
  holdingDisplay: boolean;
  /** 세션 확인 중 이전 회원의 화면과 개인정보를 가린다. */
  accountContentHidden: boolean;
  /** 서버에 연결하지 못해 세션 확인을 자동으로 다시 시도하는 중 */
  unreachable: boolean;
  /** 마지막 세션 확인이 `maxAgeMs`보다 오래됐는지 */
  isStale: (maxAgeMs: number) => boolean;
  /**
   * 화면을 가리지 않는 세션 확인(창 focus 복귀)이 진행 중이면 그 확인이 끝날 때 풀리는 Promise, 아니면 null.
   * 회원별 조회는 이 확인이 끝난 뒤 현재 세션인지 다시 보고 보낸다.
   */
  quietCheck: () => Promise<void> | null;
  /**
   * 화면을 마운트하는 데 쓰는 세션. 확인 중에는 같은 인증 세대의 마지막 세션을 유지한다.
   * 표시 제한은 accountContentHidden으로 처리하고 조회·변경 요청에는 session을 쓴다.
   */
  displaySession: ConfirmedSession | null;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function memberIdOf(state: AuthState): number | null | undefined {
  if (state.status === 'authenticated') return state.member.memberId;
  if (state.status === 'guest') return null;
  return undefined; // 아직 모름
}

function sameMember(a: Member, b: Member) {
  return a.memberId === b.memberId && a.email === b.email && a.nickname === b.nickname && a.emailVerified === b.emailVerified;
}

/**
 * 로그인 여부를 알려 주지 않는 일시적 실패인지(통신 끊김, 5xx·게이트웨이 오류, 요청 과다, 중간에 끊긴 응답).
 * 401 UNAUTHENTICATED는 fetchMe가 비로그인(null)으로 돌려주므로 여기에 오지 않는다.
 */
function isTransient(error: unknown) {
  return error instanceof ApiError
    && (error.isNetworkError || error.status >= 500 || error.status === 429 || (error.code === 'UNEXPECTED_RESPONSE' && error.status < 300));
}

/** 연결 실패 뒤 다시 확인하는 간격. 1초부터 두 배씩, 최대 15초 */
const retryDelay = (attempt: number) => Math.min(1000 * 2 ** attempt, 15_000);

/**
 * visible 뒤 이 시간 안에 이어진 focus는 같은 복귀로 본다. Alt+Tab은 전환 목록이 뜰 때 visible이 되고
 * Alt를 뗄 때 focus가 와서(실측 145~340ms), 따로 확인하면 요청이 두 번 나가고 가림도 두 배로 길어진다.
 */
const SAME_RETURN_MS = 400;

interface ActiveCheck {
  controller: AbortController;
  foreground: boolean;
  repeat: boolean;
  /** 다시 시도하려고 기다리는 중이면 바로 깨운다 */
  wake?: () => void;
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const { showToast } = useToast();
  const [state, setState] = useState<AuthState>({ status: 'restoring' });
  const stateRef = useRef<AuthState>(state);
  /** 인증 세대. 화면의 회원(비로그인·확인 전 포함)이 바뀔 때마다 증가한다. */
  const generation = useRef(0);
  /** 세션 확인 순번. 마지막에 시작한 확인만 반영한다. */
  const seq = useRef(0);
  const activeCheck = useRef<ActiveCheck | null>(null);
  /** 화면을 가리지 않는 확인(quiet)의 완료. 끝나거나 다른 확인으로 중단되면 null로 돌아간다. */
  const quietPending = useRef<Promise<void> | null>(null);
  const lastChecked = useRef(0);
  // 객체를 교체해 같은 회원으로 확인된 뒤에도 재확인 전에 시작한 조회를 구별한다.
  // hold: 확인 중에도 화면 상태와 스크롤을 유지할지 여부
  // unreachable: 서버에 연결하지 못해 다시 시도하는 중인지. 확인이 끝날 때까지 유지한다.
  const [verification, setVerification] = useState({ pending: false, hold: false, unreachable: false });
  const verificationRef = useRef(verification);
  const actorRecoveries = useRef(new Set<string>());

  const confirmedActor = useCallback((memberId: number | null | undefined, authGeneration: number, check: typeof verification): ConfirmedActor | null => {
    if (check.pending || memberId === undefined) return null;
    return {
      memberId,
      generation: authGeneration,
      isCurrent: () => generation.current === authGeneration && memberIdOf(stateRef.current) === memberId
        && verificationRef.current === check,
    };
  }, []);

  const setSessionPending = useCallback((pending: boolean, hold = false, failed = false) => {
    const current = verificationRef.current;
    const nextHold = pending && hold;
    const unreachable = pending && (failed || current.unreachable);
    if (current.pending === pending && current.hold === nextHold && current.unreachable === unreachable) return;
    const next = { pending, hold: nextHold, unreachable };
    verificationRef.current = next;
    setVerification(next);
  }, []);

  const apply = useCallback((next: AuthState) => {
    if (memberIdOf(next) !== memberIdOf(stateRef.current)) {
      generation.current += 1;
      // 저장된 토큰은 이전 회원의 세션 것이므로 버린다.
      clearCsrfToken();
    }
    stateRef.current = next;
    setState(next);
    if (next.status !== 'restoring') setSessionPending(false);
  }, [setSessionPending]);

  /** 진행 중인 세션 확인을 무효화하고 새 순번을 받는다 */
  const begin = useCallback(() => {
    activeCheck.current?.controller.abort();
    activeCheck.current = null;
    // 새 확인보다 앞서 시작한 토큰 발급은 소유자 응답이 늦어도 상태와 캐시에 반영하지 않는다.
    if (hasPendingCsrf()) clearCsrfToken();
    seq.current += 1;
    return seq.current;
  }, []);

  /** 서버가 알려 준 세션 회원을 반영한다. 알고 있던 회원과 다르면 알린다. */
  const applyServerMember = useCallback(
    (me: Member | null) => {
      lastChecked.current = Date.now();
      const prev = stateRef.current;
      const prevId = memberIdOf(prev);
      const nextId = me ? me.memberId : null;
      if (prevId !== undefined && prevId !== nextId) {
        showToast(nextId === null ? '로그인이 만료됐습니다. 다시 로그인해 주세요.' : '로그인한 계정이 바뀌어 화면을 새로 고쳤습니다.');
      }
      if (me === null) {
        if (prev.status !== 'guest') apply({ status: 'guest' });
      } else if (!(prev.status === 'authenticated' && sameMember(prev.member, me))) {
        apply({ status: 'authenticated', member: me });
      }
    },
    [apply, showToast],
  );

  /**
   * 세션을 확인한다. 회원이 바뀌었으면 true(실패·중단·지난 응답은 false).
   * 일시적 실패면 화면을 가린 채(foreground) 답을 받을 때까지 다시 확인한다. `retrying`은 이미 한 번 실패한 확인을 이어받는다.
   */
  const check = useCallback(
    async (mode: 'initial' | 'background' | 'foreground' | 'quiet', hold = false, retrying = false): Promise<boolean> => {
      if (mode === 'background' && verificationRef.current.pending) return false;
      const id = begin();
      const controller = new AbortController();
      const active: ActiveCheck = { controller, foreground: mode === 'foreground', repeat: false };
      activeCheck.current = active;
      if (mode === 'initial') apply({ status: 'restoring' });
      if (mode === 'foreground') setSessionPending(true, hold, retrying);
      if (mode === 'background' && stateRef.current.status === 'authenticated') setSessionPending(true, true);
      const gen = generation.current;
      // 확인 중에 다른 확인이 시작됐거나 회원이 바뀌었으면 이 응답은 이미 지난 정보다.
      const current = () => id === seq.current && gen === generation.current;
      try {
        // 한 요청 중의 여러 focus는 후속 확인 한 번으로 묶는다. 마지막 응답까지 같은 Promise와 가림 상태를 유지한다.
        for (let attempt = 0, wait = retrying; ;) {
          if (wait) {
            await waitForRetry(active, retryDelay(attempt));
            if (!current()) return false;
            attempt += 1;
            wait = false;
          }
          active.repeat = false;
          let me: Member | null;
          try {
            me = await fetchMe(controller.signal);
          } catch (error) {
            if (isAbortError(error) || !current()) return false;
            if (active.repeat) continue;
            if (mode === 'background' && stateRef.current.status !== 'authenticated') return false;
            if (mode === 'initial' || !isTransient(error)) {
              apply({ status: 'error' });
              return false;
            }
            if (mode === 'quiet') {
              // 확인되지 않은 화면은 더 보이지 않는다. 기다리던 요청은 여기서 풀려 보내지 않고 끝난다.
              void check('foreground', true, true);
              return false;
            }
            setSessionPending(true, verificationRef.current.hold, true);
            wait = true;
            continue;
          }
          if (!current()) return false;
          if (active.repeat) continue;
          applyServerMember(me);
          return generation.current !== gen;
        }
      } finally {
        if (activeCheck.current === active) activeCheck.current = null;
        if (id === seq.current) setSessionPending(false);
      }
    },
    [apply, applyServerMember, begin, setSessionPending],
  );

  const login = useCallback(
    async (email: string, password: string) => {
      const result = await apiLogin(email, password);
      // 로그인 성공 시 서버가 세션 ID와 CSRF 토큰을 바꾼다. 이전 토큰을 버리고 새 세션 기준으로 다시 읽는다.
      const id = begin();
      const gen = generation.current;
      clearCsrfToken();
      let me: Member | null;
      try {
        me = await fetchMe();
      } catch (error) {
        if (id === seq.current && gen === generation.current) apply({ status: 'error' });
        throw error;
      }
      // 로그인 직후의 조회도 그사이 시작된 세션 확인을 덮지 않는다.
      if (id !== seq.current || gen !== generation.current) {
        throw new ApiError(0, 'ACCOUNT_CHANGED', '로그인 상태가 바뀌었습니다. 현재 계정을 확인해 주세요.');
      }
      if (!me || me.memberId !== result.memberId) {
        // 로그인 직후 다른 탭에서 세션이 바뀐 경우. 서버의 실제 상태를 보여 주되 로그인 성공으로 처리하지 않는다.
        applyServerMember(me);
        throw new ApiError(
          0,
          'ACCOUNT_CHANGED',
          me ? '로그인한 계정과 현재 세션의 계정이 다릅니다. 로그인 상태를 확인해 주세요.' : '로그인 상태를 확인하지 못했습니다. 다시 로그인해 주세요.',
        );
      }
      lastChecked.current = Date.now();
      actorRecoveries.current.clear();
      apply({ status: 'authenticated', member: me });
      // 다음 변경 요청을 위해 새 세션의 토큰을 미리 받는다. 실패하면 그 요청에서 다시 받는다.
      ensureCsrfToken().catch(() => undefined);
    },
    [apply, applyServerMember, begin],
  );

  const logout = useCallback(async () => {
    const expected = memberIdOf(stateRef.current) ?? null;
    const id = seq.current;
    const gen = generation.current;
    try {
      await apiLogout();
    } catch (error) {
      // 공통 계층의 인증 실패 규칙(client.ts)에 따라 처리한다.
      // - UNAUTHENTICATED: 세션이 이미 끝났다 → 로그아웃된 상태로 정리
      // - ACCOUNT_CHANGED: 다른 계정의 세션이므로 로그아웃하지 않았다(로그인 상태는 이미 갱신됨)
      // - INVALID_CSRF_TOKEN 등: 일반 실패 → 그대로 알린다
      const ended =
        error instanceof ApiError &&
        (error.code === 'UNAUTHENTICATED' || (isAccountChanged(error) && memberIdOf(stateRef.current) === null));
      if (!ended) {
        if (isAccountChanged(error) && memberIdOf(stateRef.current) !== expected) {
          throw new ApiError(0, 'ACCOUNT_CHANGED', '다른 계정으로 로그인되어 있어 로그아웃하지 않았습니다. 화면을 새로 고쳤습니다.', null, error);
        }
        throw error;
      }
    }
    // 로그아웃 처리 중 다른 확인이 시작됐다면 이전 응답만으로 현재 회원을 지우지 않는다.
    if (id !== seq.current && gen === generation.current && stateRef.current.status === 'authenticated') {
      await check('foreground', true);
    }
    if ((id !== seq.current || gen !== generation.current) && stateRef.current.status !== 'guest') {
      throw new ApiError(0, 'ACCOUNT_CHANGED', '로그인 상태가 바뀌었습니다. 현재 계정을 확인해 주세요.');
    }
    begin();
    lastChecked.current = Date.now();
    actorRecoveries.current.clear();
    apply({ status: 'guest' });
  }, [apply, begin, check]);

  const retry = useCallback(() => {
    // 화면을 유지한 채 다시 시도하는 중이면 다음 시도만 앞당긴다.
    if (verificationRef.current.unreachable && activeCheck.current) {
      activeCheck.current.wake?.();
      return;
    }
    actorRecoveries.current.clear();
    void check('initial');
  }, [check]);

  const markUnverified = useCallback((observed: AuthState) => {
    if (stateRef.current !== observed) return;
    begin();
    apply({ status: 'error' });
  }, [apply, begin]);

  const revalidate = useCallback(async () => {
    const status = stateRef.current.status;
    if (status === 'restoring' || status === 'error') return false;
    return check('background');
  }, [check]);

  const verifySession = useCallback((hold = false) => {
    const status = stateRef.current.status;
    if ((status === 'guest' || status === 'authenticated') && !activeCheck.current?.foreground) void check('foreground', hold);
  }, [check]);

  /**
   * 문서가 계속 보이던 창에 focus만 돌아왔을 때의 확인. 화면(회원 정보·시트·스크롤)을 그대로 두고 세션만 다시 읽는다.
   * - 같은 회원이면 상태·세션 객체를 바꾸지 않는다(조회 결과와 열린 시트 유지).
   * - 회원이 바뀌었거나 만료됐으면 apply가 인증 세대를 올려 이전 계정 화면을 버린다(foreground 확인과 같은 결과).
   * - 이미 요청을 보낸 뒤 돌아왔다면 그 응답은 최신 상태를 보장하지 못한다. 같은 확인 안에서 다시 읽는다.
   */
  const quietVerify = useCallback(() => {
    if (activeCheck.current) {
      activeCheck.current.repeat = true;
      activeCheck.current.wake?.();
      return;
    }
    const status = stateRef.current.status;
    if (status !== 'guest' && status !== 'authenticated') return;
    // 토큰 소유자와 복귀한 세션이 다를 수 있다. 이때는 기존 화면을 가리고 이전 요청을 무효화한다.
    if (verificationRef.current.pending || hasPendingCsrf()) {
      verifySession(true);
      return;
    }
    const done = check('quiet').then(() => undefined, () => undefined);
    // 후속 확인이 끝나거나 숨김 등으로 중단될 때까지 조회와 변경 요청이 함께 기다린다.
    const pending = done.finally(() => {
      if (quietPending.current === pending) quietPending.current = null;
    });
    quietPending.current = pending;
  }, [check, verifySession]);

  const quietCheck = useCallback(() => quietPending.current, []);

  const isStale = useCallback((maxAgeMs: number) => Date.now() - lastChecked.current > maxAgeMs, []);

  // 공통 API 계층에 현재 로그인 상태와 세션 확인 결과를 연결한다.
  useEffect(() => {
    setAuthHooks({
      snapshot: () => ({ memberId: memberIdOf(stateRef.current) ?? null, generation: generation.current }),
      confirmedActor: () => confirmedActor(memberIdOf(stateRef.current), generation.current, verificationRef.current),
      onActorRejected: (actor, request, reason) => {
        if (!actor.isCurrent()) return;
        if (reason === 'unverified' || actorRecoveries.current.has(request)) {
          begin();
          apply({ status: 'error' });
          return;
        }
        // 같은 API에서 일치가 확인될 때까지 자동 복구는 1회만 한다.
        actorRecoveries.current.add(request);
        void check('initial');
      },
      onActorVerified: (actor, request) => {
        if (actor.isCurrent()) actorRecoveries.current.delete(request);
      },
      sessionObserver: () => {
        // 세대가 같아도 더 최근에 시작한 세션 확인이 우선한다. 확인 중에 시작한 부수적인 관찰은 쓰지 않는다.
        if (activeCheck.current || verificationRef.current.pending || stateRef.current.status === 'error') return;
        const id = seq.current;
        const gen = generation.current;
        return (member) => {
          if (id === seq.current && gen === generation.current) applyServerMember(member);
        };
      },
      revalidate: () => {
        void revalidate();
      },
      quietCheck: () => quietPending.current,
    });
    return () => setAuthHooks(null);
  }, [apply, applyServerMember, begin, check, confirmedActor, revalidate]);

  // 새로고침·첫 진입 시 세션 복원
  useEffect(() => {
    void check('initial');
    return () => activeCheck.current?.controller.abort();
  }, [check]);

  // 다른 탭에서 로그아웃·계정 전환했거나 세션이 만료됐는지 탭 복귀 때 확인한다.
  useEffect(() => {
    /** 보이기 시작해 확인을 보낸 시각. 이어지는 focus 하나만 같은 복귀로 묶는다(숨김·blur·묶은 뒤에는 초기화). */
    let returnedAt = -Infinity;
    const onVisibility = () => {
      returnedAt = -Infinity;
      if (document.visibilityState === 'visible') {
        // focus를 기다리지 않고 바로 확인해 가리는 시간을 줄인다. 숨은 동안의 계정 변경은 이 확인이 모두 반영한다.
        // focus가 먼저 온 복귀(창 활성화)는 뒤따를 focus가 없으므로 묶지 않는다.
        if (!document.hasFocus()) returnedAt = performance.now();
        verifySession(true);
      } else if (memberIdOf(stateRef.current) !== undefined) {
        begin();
        setSessionPending(true, true);
      }
    };
    const onBlur = (event: FocusEvent) => {
      if (event.target === window) returnedAt = -Infinity;
    };
    // 다른 브라우저 창에서 돌아왔지만 문서는 계속 보였던 경우(나란히 두거나 일부만 겹친 창).
    // 창이 완전히 가려지거나 최소화되면 브라우저가 문서를 hidden으로 바꾸므로 onVisibility 경로를 탄다.
    // 그동안 화면이 보였으므로 가리지 않고 확인한다. 숨김을 거친 복귀는 onVisibility가 이미 가려 두었다.
    const onFocus = (event: FocusEvent) => {
      if (event.target !== window || !event.isTrusted || document.visibilityState !== 'visible') return;
      const sameReturn = performance.now() - returnedAt < SAME_RETURN_MS;
      returnedAt = -Infinity;
      if (!sameReturn) quietVerify();
    };
    document.addEventListener('visibilitychange', onVisibility);
    // 화면의 focus 재조회(useOnVisible)보다 먼저 확인을 시작한다(capture: 같은 대상에서 먼저 호출된다).
    window.addEventListener('focus', onFocus, true);
    window.addEventListener('blur', onBlur, true);
    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      window.removeEventListener('focus', onFocus, true);
      window.removeEventListener('blur', onBlur, true);
    };
  }, [begin, quietVerify, setSessionPending, verifySession]);

  const memberId = memberIdOf(state);
  const authGeneration = generation.current;
  const session = useMemo(() => confirmedActor(memberId, authGeneration, verification),
    [authGeneration, confirmedActor, memberId, verification]);
  const lastSession = useRef<ConfirmedSession | null>(null);
  if (session) lastSession.current = session;
  const holdingDisplay = verification.pending && verification.hold;
  const accountContentHidden = verification.pending && state.status === 'authenticated';
  const held = lastSession.current;
  const displaySession = session
    ?? (holdingDisplay && held && held.generation === authGeneration && held.memberId === memberId ? held : null);

  const value = useMemo<AuthContextValue>(
    () => ({
      state,
      member: state.status === 'authenticated' ? state.member : null,
      generation: authGeneration,
      session,
      login,
      logout,
      retry,
      markUnverified,
      revalidate,
      verifySession: () => verifySession(false),
      isStale,
      quietCheck,
      holdingDisplay,
      accountContentHidden,
      unreachable: verification.unreachable,
      displaySession,
    }),
    [state, authGeneration, session, login, logout, retry, markUnverified, revalidate, verifySession, isStale, quietCheck, holdingDisplay, accountContentHidden, verification.unreachable, displaySession],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

/** 다음 시도까지 기다린다. 네트워크가 돌아오거나(online), 창으로 돌아오거나, 직접 다시 시도하면 바로 이어 간다. */
function waitForRetry(active: ActiveCheck, ms: number) {
  return new Promise<void>((resolve) => {
    const { signal } = active.controller;
    const done = () => {
      window.clearTimeout(timer);
      window.removeEventListener('online', done);
      signal.removeEventListener('abort', done);
      active.wake = undefined;
      resolve();
    };
    const timer = window.setTimeout(done, ms);
    window.addEventListener('online', done);
    signal.addEventListener('abort', done);
    active.wake = done;
  });
}

/** 공용 시트는 인증 화면 밖에서도 사용할 수 있다. */
export function useAccountContentHidden(): boolean {
  return useContext(AuthContext)?.accountContentHidden ?? false;
}

export function useAuth() {
  const ctx = useContext(AuthContext);
  if (!ctx) throw new Error('useAuth must be used within AuthProvider');
  return ctx;
}

/**
 * 로그인 후 돌아갈 경로. 같은 출처의 앱 경로만 허용하고 인증 화면은 제외한다.
 * 정규화한 최종 값도 다시 검사한다(`/a/..//host`처럼 정규화 뒤 `//host`가 되는 입력).
 * 신뢰할 수 없으면 null이며, 호출한 쪽은 게시판으로 보낸다.
 */
export function safeNextPath(value: string | null | undefined): string | null {
  if (!value || !value.startsWith('/') || value.startsWith('//') || value.startsWith('/\\')) return null;
  try {
    const origin = window.location.origin;
    const url = new URL(value, origin);
    if (url.origin !== origin) return null;
    // 경로 앞의 연속된 슬래시는 하나로 합친다. `//host`는 다른 출처로 해석되므로 그대로 두지 않는다.
    const pathname = url.pathname.replace(/^\/{2,}/, '/');
    if (pathname === '/login' || pathname === '/signup') return null;
    const result = `${pathname}${url.search}${url.hash}`;
    // 최종 값이 같은 출처의 루트 절대경로로 해석되는지 확인한다.
    if (!result.startsWith('/') || result.startsWith('//') || new URL(result, origin).origin !== origin) return null;
    return result;
  } catch {
    return null;
  }
}
