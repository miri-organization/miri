/**
 * 프로토타입 전용 데모 상태(역할·모집 상태·AI 분석 상태). 실제 인증이나 상태 전이가 아니다.
 * 실제 앱 트리에는 없고, 영수증·AI 단계 참고용으로 보존한 구매 관리 프로토타입(PurchasePagePrototype)과
 * 영수증 모달(ReceiptModal)만 쓴다. 기본값은 그 프로토타입이 보여 주는 담당자·구매 진행 중이다.
 */
import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';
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
  const [state, setState] = useState<DemoState>({ role: 'HOST', status: null, analysis: 'DONE' });
  // 토스트는 공통 토스트로 표시한다.
  const { showToast } = useToast();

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
