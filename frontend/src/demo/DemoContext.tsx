/**
 * 데모 전용 상태: 화면 확인을 위해 역할·모집 상태·AI 분석 상태를 바꿔 본다.
 * 실제 인증이나 상태 전이가 아니며, 기능 단계에서 제거한다.
 */
import { createContext, useContext, useEffect, useMemo, useState, type ReactNode } from 'react';
import { useAuth } from '../auth/AuthContext';
import { useToast } from '../components/toast';
import type { AnalysisState, RecruitmentStatus, Role } from '../domain/types';

export interface DemoState {
  role: Role;
  /** null이면 예시 데이터의 상태를 그대로 사용 */
  status: RecruitmentStatus | null;
  analysis: AnalysisState;
}

interface DemoContextValue extends DemoState {
  set: (patch: Partial<DemoState>) => void;
  showToast: (message: string) => void;
}

const DemoContext = createContext<DemoContextValue | null>(null);

export function DemoProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<DemoState>({ role: 'PARTICIPANT', status: null, analysis: 'DONE' });
  // 토스트는 공통 토스트로 표시한다.
  const { showToast } = useToast();
  const { state: auth } = useAuth();

  // 아직 Mock으로 동작하는 화면(F-3 이후 전환)이 실제 로그인 여부와 어긋나지 않도록 데모 역할을 맞춘다.
  // 비로그인은 GUEST, 로그인했는데 GUEST이면 MEMBER. 로그인 상태에서의 담당자·참여자 전환은 데모 스위치로 확인한다.
  useEffect(() => {
    if (auth.status === 'guest') setState((s) => (s.role === 'GUEST' ? s : { ...s, role: 'GUEST' }));
    if (auth.status === 'authenticated') setState((s) => (s.role === 'GUEST' ? { ...s, role: 'MEMBER' } : s));
  }, [auth.status]);

  const value = useMemo<DemoContextValue>(
    () => ({
      ...state,
      set: (patch) => setState((s) => ({ ...s, ...patch })),
      showToast,
    }),
    [state, showToast],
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
