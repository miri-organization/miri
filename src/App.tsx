import { useEffect } from 'react';
import { Route, Routes, useLocation } from 'react-router';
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
          <Route path="r/:id/purchase" element={<PurchasePage />} />
          <Route path="new" element={<NewRecruitmentPage />} />
          <Route path="me" element={<MePage />} />
          <Route path="me/activity" element={<ActivityPage />} />
          <Route path="login" element={<LoginPage />} />
          <Route path="signup" element={<SignupPage />} />
          <Route path="*" element={<NotFoundPage />} />
        </Route>
      </Routes>
    </>
  );
}
