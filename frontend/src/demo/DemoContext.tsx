/**
 * 데모 전용 상태 + Mock 인증(회원가입/로그인/로그아웃) 및 localStorage 영속화.
 */
import { createContext, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import type { AnalysisState, CurrentUser, Order, Recruitment, RecruitmentStatus, Role } from '../domain/types';
import {
  authExamples,
  currentUser as defaultUser,
  ordersByRecruitment as initialOrders,
  recruitments as initialRecruitments,
} from '../mock/sampleData';

const STORAGE_RECRUITMENTS_KEY = 'miri_demo_recruitments_v1';
const STORAGE_ORDERS_KEY = 'miri_demo_orders_v1';
const STORAGE_ACCOUNTS_KEY = 'miri_demo_accounts_v1';
const STORAGE_SESSION_KEY = 'miri_demo_session_v1';

export interface StoredAccount extends CurrentUser {
  password: string;
}

export interface DemoState {
  role: Role;
  /** null이면 예시 데이터의 상태를 그대로 사용 */
  status: RecruitmentStatus | null;
  analysis: AnalysisState;
}

export interface SubmittedOrderItem {
  menu: string;
  option: string;
  quantity: number;
}

interface DemoContextValue extends DemoState {
  set: (patch: Partial<DemoState>) => void;
  toast: string | null;
  showToast: (message: string) => void;
  /** 현재 로그인한 사용자 (비로그인 시 null) */
  user: CurrentUser | null;
  accounts: StoredAccount[];
  login: (email: string, password: string) => { ok: boolean; error?: string };
  signup: (params: { email: string; nickname: string; password: string }) => {
    ok: boolean;
    field?: 'email' | 'nickname';
    error?: string;
  };
  logout: () => void;
  recruitments: Recruitment[];
  addRecruitment: (item: Recruitment) => void;
  updateRecruitment: (id: string, patch: Partial<Recruitment>) => void;
  ordersByRecruitment: Record<string, Order[]>;
  saveMyOrder: (recruitmentId: string, items: SubmittedOrderItem[], memberId?: string) => void;
  resetDemoData: () => void;
}

const DemoContext = createContext<DemoContextValue | null>(null);

const DEFAULT_ACCOUNTS: StoredAccount[] = [
  {
    id: defaultUser.id,
    nickname: defaultUser.nickname,
    email: defaultUser.email,
    password: authExamples.demoLogin.password,
  },
];

function loadFromStorage<T>(key: string, fallback: T): T {
  try {
    const raw = window.localStorage.getItem(key);
    if (!raw) return fallback;
    return JSON.parse(raw) as T;
  } catch {
    return fallback;
  }
}

export function DemoProvider({ children }: { children: ReactNode }) {
  const [accounts, setAccounts] = useState<StoredAccount[]>(() =>
    loadFromStorage(STORAGE_ACCOUNTS_KEY, DEFAULT_ACCOUNTS),
  );
  const [user, setUser] = useState<CurrentUser | null>(() =>
    loadFromStorage<CurrentUser | null>(STORAGE_SESSION_KEY, defaultUser),
  );
  const [state, setState] = useState<DemoState>(() => ({
    role: loadFromStorage<CurrentUser | null>(STORAGE_SESSION_KEY, defaultUser) ? 'PARTICIPANT' : 'GUEST',
    status: null,
    analysis: 'DONE',
  }));
  const [toast, setToast] = useState<string | null>(null);

  const [recruitmentList, setRecruitmentList] = useState<Recruitment[]>(() =>
    loadFromStorage(STORAGE_RECRUITMENTS_KEY, initialRecruitments),
  );
  const [ordersMap, setOrdersMap] = useState<Record<string, Order[]>>(() =>
    loadFromStorage(STORAGE_ORDERS_KEY, initialOrders),
  );

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_ACCOUNTS_KEY, JSON.stringify(accounts));
    } catch {
      // ignore
    }
  }, [accounts]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_SESSION_KEY, JSON.stringify(user));
    } catch {
      // ignore
    }
  }, [user]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_RECRUITMENTS_KEY, JSON.stringify(recruitmentList));
    } catch {
      // ignore
    }
  }, [recruitmentList]);

  useEffect(() => {
    try {
      window.localStorage.setItem(STORAGE_ORDERS_KEY, JSON.stringify(ordersMap));
    } catch {
      // ignore
    }
  }, [ordersMap]);

  const value = useMemo<DemoContextValue>(
    () => ({
      ...state,
      set: (patch) => {
        setState((s) => {
          const next = { ...s, ...patch };
          // 데모 리모컨에서 GUEST로 바꾸면 비로그인 상태처럼 동작, 로그인 역할로 바꾸면 세션 복원
          if (patch.role === 'GUEST') {
            setUser(null);
          } else if (patch.role && !user) {
            const fallbackUser = accounts[0] ?? defaultUser;
            setUser({ id: fallbackUser.id, nickname: fallbackUser.nickname, email: fallbackUser.email });
          }
          return next;
        });
      },
      toast,
      showToast: (message) => {
        setToast(message);
        window.setTimeout(() => setToast((t) => (t === message ? null : t)), 2600);
      },
      user,
      accounts,
      login: (email, password) => {
        const normalized = email.trim().toLowerCase();
        const found = accounts.find(
          (acc) => acc.email.toLowerCase() === normalized && acc.password === password,
        );
        if (!found) {
          return { ok: false, error: '이메일 또는 비밀번호를 확인해 주세요.' };
        }
        const sessionUser: CurrentUser = { id: found.id, nickname: found.nickname, email: found.email };
        setUser(sessionUser);
        setState((s) => ({ ...s, role: 'MEMBER', status: null }));
        return { ok: true };
      },
      signup: ({ email, nickname, password }) => {
        const normEmail = email.trim().toLowerCase();
        const normNick = nickname.trim();

        const emailTaken =
          authExamples.takenEmails.filter((e) => e !== defaultUser.email).includes(normEmail) ||
          accounts.some((acc) => acc.email.toLowerCase() === normEmail);
        if (emailTaken) {
          return { ok: false, field: 'email', error: '이미 사용 중인 이메일이에요' };
        }

        const nickTaken =
          authExamples.takenNicknames.filter((n) => n !== defaultUser.nickname).includes(normNick) ||
          accounts.some((acc) => acc.nickname === normNick);
        if (nickTaken) {
          return { ok: false, field: 'nickname', error: '이미 사용 중인 닉네임이에요. 다른 닉네임을 정해 주세요' };
        }

        const newAccount: StoredAccount = {
          id: `u-${Date.now()}`,
          email: normEmail,
          nickname: normNick,
          password,
        };
        setAccounts((prev) => [...prev, newAccount]);
        setUser({ id: newAccount.id, nickname: newAccount.nickname, email: newAccount.email });
        setState((s) => ({ ...s, role: 'MEMBER', status: null }));
        return { ok: true };
      },
      logout: () => {
        setUser(null);
        setState((s) => ({ ...s, role: 'GUEST', status: null }));
      },
      recruitments: recruitmentList,
      addRecruitment: (item) => {
        setRecruitmentList((prev) => [item, ...prev]);
        setOrdersMap((prev) => ({ ...prev, [item.id]: [] }));
      },
      updateRecruitment: (id, patch) =>
        setRecruitmentList((prev) => prev.map((r) => (r.id === id ? { ...r, ...patch } : r))),
      ordersByRecruitment: ordersMap,
      saveMyOrder: (recruitmentId, items, memberId) => {
        const activeId = memberId ?? user?.id ?? defaultUser.id;
        const activeAcc = accounts.find((a) => a.id === activeId);
        const activeNickname = activeAcc?.nickname ?? user?.nickname ?? defaultUser.nickname;

        const targetRec = recruitmentList.find((r) => r.id === recruitmentId);
        const isSampleId = /^r-1\d{2}$/.test(recruitmentId);
        const baseOrders =
          ordersMap[recruitmentId] ?? (isSampleId ? (ordersMap['r-101'] ?? []) : []);

        const isHost = targetRec?.host.id === activeId;
        const formattedItems = items.map((item, idx) => ({
          id: `oi-${Date.now()}-${idx}`,
          menu: item.menu.trim(),
          option: item.option.trim() || '기본',
          quantity: item.quantity,
          actualQuantity: null,
        }));

        const othersOrders = baseOrders.filter((o) => o.member.id !== activeId);
        const nextOrders: Order[] =
          formattedItems.length === 0
            ? othersOrders
            : [
                ...othersOrders,
                {
                  member: { id: activeId, nickname: activeNickname },
                  isHost,
                  items: formattedItems,
                  requestedAmount: null,
                },
              ];

        setOrdersMap((prev) => ({ ...prev, [recruitmentId]: nextOrders }));

        const totalOrdered = nextOrders.reduce(
          (sum, order) => sum + order.items.reduce((s, it) => s + it.quantity, 0),
          0,
        );
        setRecruitmentList((prev) =>
          prev.map((r) => (r.id === recruitmentId ? { ...r, orderedQuantity: totalOrdered } : r)),
        );
      },
      resetDemoData: () => {
        window.localStorage.removeItem(STORAGE_RECRUITMENTS_KEY);
        window.localStorage.removeItem(STORAGE_ORDERS_KEY);
        window.localStorage.removeItem(STORAGE_ACCOUNTS_KEY);
        window.localStorage.removeItem(STORAGE_SESSION_KEY);
        setAccounts(DEFAULT_ACCOUNTS);
        setUser(defaultUser);
        setRecruitmentList(initialRecruitments);
        setOrdersMap(initialOrders);
      },
    }),
    [state, toast, user, accounts, recruitmentList, ordersMap],
  );

  return <DemoContext.Provider value={value}>{children}</DemoContext.Provider>;
}

export function useDemo() {
  const ctx = useContext(DemoContext);
  if (!ctx) throw new Error('useDemo must be used within DemoProvider');
  return ctx;
}

export interface DemoPreset {
  id: string;
  label: string;
  role: Role;
  status: RecruitmentStatus;
  path: string;
}

export const DEMO_PRESETS: DemoPreset[] = [
  { id: 'p1', label: '비로그인 · 모집 중', role: 'GUEST', status: 'OPEN', path: '/r/r-101' },
  { id: 'p2', label: '참여자 · 모집 중', role: 'PARTICIPANT', status: 'OPEN', path: '/r/r-101' },
  { id: 'p3', label: '담당자 · 모집 중', role: 'HOST', status: 'OPEN', path: '/r/r-101' },
  { id: 'p4', label: '담당자 · 모집 마감', role: 'HOST', status: 'CLOSED', path: '/r/r-101' },
  { id: 'p5', label: '담당자 · 구매 관리', role: 'HOST', status: 'PURCHASING', path: '/r/r-101/purchase' },
  { id: 'p6', label: '참여자 · 구매 확인 완료', role: 'PARTICIPANT', status: 'PURCHASE_CONFIRMED', path: '/r/r-101' },
  { id: 'p7', label: '참여자 · 모집 취소', role: 'PARTICIPANT', status: 'CANCELLED', path: '/r/r-103' },
  { id: 'p8', label: '담당자 · 종료 (전달할 음료 없음)', role: 'HOST', status: 'COMPLETED', path: '/r/r-104' },
];