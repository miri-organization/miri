/** 인증 상태에 따른 경로 접근 제어 */
import type { ReactNode } from 'react';
import { Navigate, useSearchParams } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import { LoginRequired } from '../pages/NotFoundPage';
import L from '../pages/layout.module.css';
import { safeNextPath, useAuth } from './AuthContext';

/**
 * 회원 전용 화면. 복원 중에는 화면을 보류하고, 비로그인은 로그인 안내(로그인 후 이 화면으로 복귀)를 보여 준다.
 * 상세 권한(HOST 등)은 각 화면이 서버 응답의 viewerRole로 판단한다.
 */
export function RequireAuth({ title, message, children }: { title: string; message: string; children: ReactNode }) {
  const { state, retry } = useAuth();
  if (state.status === 'restoring') return <AuthPending title={title} />;
  if (state.status === 'error') {
    return (
      <>
        <MobileHeader title={title} />
        <div className={`${L.page} ${L.narrow}`}>
          <div className={L.empty}>
            <Icon name="alert" size={28} />
            <h2>로그인 상태를 확인하지 못했어요</h2>
            <p>서버에 연결하지 못했어요. 네트워크 상태를 확인하고 다시 시도해 주세요.</p>
            <Button variant="secondary" onClick={retry}>
              다시 시도
            </Button>
          </div>
        </div>
      </>
    );
  }
  if (state.status === 'guest') return <LoginRequired title={title} message={message} />;
  return <>{children}</>;
}

/**
 * 로그인·가입 화면. 로그인 상태가 되면 원래 화면(`?next=`) 또는 게시판으로 보낸다.
 * 기존 세션을 확인하는 동안에는 폼을 보여 주지 않는다(이미 로그인한 세션에서 제출하지 않도록).
 */
export function GuestOnly({ title, children }: { title: string; children: ReactNode }) {
  const { state } = useAuth();
  const [params] = useSearchParams();
  if (state.status === 'restoring') return <AuthPending title={title} />;
  if (state.status === 'authenticated') {
    return <Navigate to={safeNextPath(params.get('next')) ?? '/'} replace />;
  }
  return <>{children}</>;
}

function AuthPending({ title }: { title: string }) {
  return (
    <>
      <MobileHeader title={title} />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty} role="status">
          <Icon name="clock" size={28} />
          <h2>로그인 상태를 확인하고 있어요</h2>
        </div>
      </div>
    </>
  );
}
