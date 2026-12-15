import { useEffect, useRef } from 'react';
import { Route, Routes, useLocation } from 'react-router';
import { useAuth } from './auth/AuthContext';
import { GuestOnly, RequireAuth } from './auth/routes';
import { AppShell } from './components/AppShell';
import { ActivityPage } from './pages/ActivityPage';
import { BoardPage } from './pages/BoardPage';
import { LoginPage, SignupPage } from './pages/AuthPages';
import { MePage } from './pages/MePage';
import { NewRecruitmentPage } from './pages/NewRecruitmentPage';
import { NotFoundPage } from './pages/NotFoundPage';
import { PaymentFailPage, PaymentSuccessPage } from './pages/PaymentReturnPage';
import { PurchasePage } from './pages/PurchasePage';
import { RecruitmentDetailPage } from './pages/RecruitmentDetailPage';

function ScrollToTop() {
  const { pathname } = useLocation();
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);
  return null;
}

/** 화면이 다시 채워지기를 기다리는 최대 시간 */
const RESTORE_LIMIT_MS = 5000;

/**
 * 로그인 상태를 확인하지 못해 회원 화면이 내려갔다가 같은 계정·같은 주소로 다시 열리면 보던 위치로 돌아간다.
 * 탭 복귀 확인은 화면을 그대로 두므로 여기까지 오지 않는다. 로그아웃·만료·계정 변경·이동이면 위치를 버린다.
 */
function RestoreScroll() {
  const { key } = useLocation();
  const { state } = useAuth();
  const memberId = state.status === 'authenticated' ? state.member.memberId : null;
  const shown = useRef({ memberId, key });
  const kept = useRef<{ memberId: number; key: string; top: number } | null>(null);
  // 화면이 내려가면 문서가 짧아져 위치를 잃으므로 DOM이 바뀌기 전(렌더 중)에 읽어 둔다.
  if (memberId === null && shown.current.memberId !== null && shown.current.key === key) {
    kept.current = { memberId: shown.current.memberId, key, top: window.scrollY };
  }
  if (state.status === 'guest' || kept.current?.key !== key) kept.current = null;
  shown.current = { memberId, key };

  useEffect(() => {
    const target = kept.current;
    if (memberId === null || !target) return;
    kept.current = null;
    if (target.memberId !== memberId || target.top === 0) return;
    const stopOn = ['wheel', 'touchstart', 'pointerdown', 'keydown'];
    const stop = () => {
      window.clearTimeout(timer);
      observer.disconnect();
      stopOn.forEach((type) => window.removeEventListener(type, stop));
    };
    // 조회가 끝나 문서가 충분히 길어지면 한 번 옮긴다. 그 전에 사용자가 조작하면 그만둔다.
    const observer = new ResizeObserver(() => {
      if (document.documentElement.scrollHeight - window.innerHeight < target.top) return;
      window.scrollTo(0, target.top);
      stop();
    });
    const timer = window.setTimeout(stop, RESTORE_LIMIT_MS);
    stopOn.forEach((type) => window.addEventListener(type, stop, { passive: true }));
    observer.observe(document.body);
    return stop;
  }, [memberId, key]);
  return null;
}

export function App() {
  return (
    <>
      <ScrollToTop />
      <RestoreScroll />
      <Routes>
        <Route element={<AppShell />}>
          <Route index element={<BoardPage />} />
          <Route path="r/:id" element={<RecruitmentDetailPage />} />
          <Route
            path="r/:id/purchase"
            element={
              <RequireAuth title="구매 관리" message="구매 관리는 모집 담당자가 로그인한 뒤 사용할 수 있습니다.">
                <PurchasePage />
              </RequireAuth>
            }
          />
          {/* 토스 결제창 복귀 경로(Task 9). 승인은 서버 A2가 하고 결과는 모집 상세로 돌려보낸다 */}
          <Route
            path="r/:id/pay/success"
            element={
              <RequireAuth title="결제 확인" message="결제를 시작한 계정으로 로그인하면 결제 승인을 이어서 확인합니다.">
                <PaymentSuccessPage />
              </RequireAuth>
            }
          />
          <Route path="r/:id/pay/fail" element={<PaymentFailPage />} />
          <Route
            path="new"
            element={
              <RequireAuth title="모집 작성" message="커피를 사러 갈 때 모집글을 올리면 같은 건물 사람들이 주문을 담습니다.">
                <NewRecruitmentPage />
              </RequireAuth>
            }
          />
          <Route
            path="me"
            element={
              <RequireAuth title="내 정보" message="로그인하면 닉네임과 내 활동을 확인할 수 있습니다.">
                <MePage />
              </RequireAuth>
            }
          />
          <Route
            path="me/activity"
            element={
              <RequireAuth title="내 활동" message="작성하거나 참여한 모집을 다시 볼 수 있습니다.">
                <ActivityPage />
              </RequireAuth>
            }
          />
          <Route
            path="login"
            element={
              <GuestOnly title="로그인">
                <LoginPage />
              </GuestOnly>
            }
          />
          <Route
            path="signup"
            element={
              <GuestOnly title="가입하기">
                <SignupPage />
              </GuestOnly>
            }
          />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </>
  );
}
