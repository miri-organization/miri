/** 인증 상태에 따른 경로 접근 제어 */
import { useEffect, useState, type ReactNode } from 'react';
import { Navigate, useLocation, useSearchParams } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import { LoginRequired } from '../pages/NotFoundPage';
import L from '../pages/layout.module.css';
import { safeNextPath, useAuth } from './AuthContext';

/** 회원 전용 화면에 들어올 때 세션을 다시 확인하는 기준. 이보다 최근에 확인했으면 바로 보여 준다. */
const ENTRY_CHECK_MAX_AGE_MS = 10_000;

/**
 * 회원 전용 화면. 복원 중에는 화면을 보류하고, 비로그인은 로그인 안내(로그인 후 이 화면으로 복귀)를 보여 준다.
 * 들어올 때 마지막 세션 확인이 오래됐으면 서버 세션을 먼저 확인한다(서버 재시작·만료 뒤 셸만 로그인 상태로 남는 경우).
 * 상세 권한(HOST 등)은 각 화면이 서버 응답의 viewerRole로 판단한다.
 */
export function RequireAuth({ title, message, children }: { title: string; message: string; children: ReactNode }) {
  const { state, revalidate, isStale } = useAuth();
  const { key } = useLocation();
  const [verifying, setVerifying] = useState(() => state.status === 'authenticated' && isStale(ENTRY_CHECK_MAX_AGE_MS));

  useEffect(() => {
    if (state.status !== 'authenticated' || !isStale(ENTRY_CHECK_MAX_AGE_MS)) {
      setVerifying(false);
      return;
    }
    let active = true;
    setVerifying(true);
    void revalidate().finally(() => {
      if (active) setVerifying(false);
    });
    return () => {
      active = false;
    };
    // 화면에 들어올 때(경로 이동마다)만 확인한다. 인증 상태가 바뀌면 아래 분기가 처리한다.
  }, [key]);

  if (state.status === 'restoring' || (verifying && state.status === 'authenticated')) return <AuthPending title={title} />;
  if (state.status === 'error') {
    return (
      <>
        <MobileHeader title={title} />
        <div className={`${L.page} ${L.narrow}`}>
          <AuthRecovery />
        </div>
      </>
    );
  }
  if (state.status === 'guest') return <LoginRequired title={title} message={message} />;
  return <>{children}</>;
}

export function AuthRecovery() {
  const { retry } = useAuth();
  const { pathname, search, hash } = useLocation();
  const next = encodeURIComponent(pathname + search + hash);
  return (
    <div className={L.empty}>
      <Icon name="alert" size={28} />
      <h2><span role="alert">로그인 상태를 확인하지 못했어요</span></h2>
      <p>로그인 상태를 다시 확인하거나 로그인해 주세요.</p>
      <Button variant="secondary" onClick={retry}>다시 시도</Button>
      <Button to={`/login?next=${next}`}>로그인</Button>
    </div>
  );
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

export function AuthPending({ title, back }: { title: string; back?: string }) {
  return (
    <>
      <MobileHeader title={title} back={back} />
      <div className={`${L.page} ${L.narrow}`}>
        <div className={L.empty} role="status">
          <Icon name="clock" size={28} />
          <h2>로그인 상태를 확인하고 있어요</h2>
        </div>
      </div>
    </>
  );
}
