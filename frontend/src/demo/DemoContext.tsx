/**
 * 데모 전용 상태: 화면 확인을 위해 역할·모집 상태·AI 분석 상태를 바꿔 본다.
 * 실제 인증이나 상태 전이가 아니며, 기능 단계에서 제거한다.
 */
import { createContext, useContext, useMemo, useState, type ReactNode } from 'react';
import type { AnalysisState, Order, Recruitment, RecruitmentStatus, Role } from '../domain/types';
import { currentUser, ordersByRecruitment as initialOrders, recruitments as initialRecruitments } from '../mock/sampleData';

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
  recruitments: Recruitment[];
  addRecruitment: (item: Recruitment) => void;
  updateRecruitment: (id: string, patch: Partial<Recruitment>) => void;
  ordersByRecruitment: Record<string, Order[]>;
  saveMyOrder: (recruitmentId: string, items: SubmittedOrderItem[], memberId?: string) => void;
}

const DemoContext = createContext<DemoContextValue | null>(null);

export function DemoProvider({ children }: { children: ReactNode }) {
  const [state, setState] = useState<DemoState>({ role: 'PARTICIPANT', status: null, analysis: 'DONE' });
  const [toast, setToast] = useState<string | null>(null);
  const [recruitmentList, setRecruitmentList] = useState<Recruitment[]>(() => initialRecruitments);
  const [ordersMap, setOrdersMap] = useState<Record<string, Order[]>>(() => initialOrders);

  const value = useMemo<DemoContextValue>(
    () => ({
      ...state,
      set: (patch) => setState((s) => ({ ...s, ...patch })),
      toast,
      showToast: (message) => {
        setToast(message);
        window.setTimeout(() => setToast((t) => (t === message ? null : t)), 2600);
      },
      recruitments: recruitmentList,
      addRecruitment: (item) => {
        setRecruitmentList((prev) => [item, ...prev]);
        setOrdersMap((prev) => ({ ...prev, [item.id]: [] }));
      },
      updateRecruitment: (id, patch) =>
        setRecruitmentList((prev) => prev.map((r) => (r.id === id ? { ...r, ...patch } : r))),
      ordersByRecruitment: ordersMap,
      saveMyOrder: (recruitmentId, items, memberId = currentUser.id) => {
        const targetRec = recruitmentList.find((r) => r.id === recruitmentId);
        const baseOrders = ordersMap[recruitmentId] ?? [];

        const isHost = targetRec?.host.id === memberId;
        const formattedItems = items.map((item, idx) => ({
          id: `oi-${Date.now()}-${idx}`,
          menu: item.menu.trim(),
          option: item.option.trim() || '기본',
          quantity: item.quantity,
          actualQuantity: null,
        }));

        const othersOrders = baseOrders.filter((o) => o.member.id !== memberId);
        const nextOrders: Order[] =
          formattedItems.length === 0
            ? othersOrders
            : [
                ...othersOrders,
                {
                  member: {
                    id: memberId,
                    nickname: memberId === currentUser.id ? currentUser.nickname : memberId,
                  },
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
    }),
    [state, toast, recruitmentList, ordersMap],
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