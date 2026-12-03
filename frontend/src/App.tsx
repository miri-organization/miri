import { useEffect } from 'react';
import { Route, Routes, useLocation } from 'react-router';
import { GuestOnly, RequireAuth } from './auth/routes';
import { AppShell } from './components/AppShell';
import { ActivityPage } from './pages/ActivityPage';
import { BoardPage } from './pages/BoardPage';
import { LoginPage, SignupPage } from './pages/AuthPages';
import { MePage } from './pages/MePage';
import { NewRecruitmentPage } from './pages/NewRecruitmentPage';
import { NotFoundPage } from './pages/NotFoundPage';
import { PurchasePage } from './pages/PurchasePage';
import { RecruitmentDetailPage } from './pages/RecruitmentDetailPage';

function ScrollToTop() {
  const { pathname } = useLocation();
  useEffect(() => {
    window.scrollTo(0, 0);
  }, [pathname]);
  return null;
}

export function App() {
  return (
    <>
      <ScrollToTop />
      <Routes>
        <Route element={<AppShell />}>
          <Route index element={<BoardPage />} />
          <Route path="r/:id" element={<RecruitmentDetailPage />} />
          <Route
            path="r/:id/purchase"
            element={
              <RequireAuth title="구매 관리" message="구매 관리는 모집 담당자가 로그인한 뒤 사용할 수 있어요.">
                <PurchasePage />
              </RequireAuth>
            }
          />
          <Route
            path="new"
            element={
              <RequireAuth title="모집 작성" message="커피를 사러 갈 때 모집글을 올리면 같은 건물 사람들이 주문을 담아요.">
                <NewRecruitmentPage />
              </RequireAuth>
            }
          />
          <Route
            path="me"
            element={
              <RequireAuth title="내 정보" message="로그인하면 닉네임과 내 활동을 확인할 수 있어요.">
                <MePage />
              </RequireAuth>
            }
          />
          <Route
            path="me/activity"
            element={
              <RequireAuth title="내 활동" message="작성하거나 참여한 모집을 다시 볼 수 있어요.">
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
