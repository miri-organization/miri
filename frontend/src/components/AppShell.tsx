import type { ReactNode } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { useAuth } from '../auth/AuthContext';
import { Icon, type IconName } from './Icon';
import { Logo } from './Logo';
import { useToast } from './toast';
import { Button } from './ui';
import mask from './mask.module.css';
import s from './AppShell.module.css';

const NAV: { to: string; label: string; icon: IconName; match: (p: string) => boolean }[] = [
  { to: '/', label: '게시판', icon: 'board', match: (p) => p === '/' || p.startsWith('/r/') },
  { to: '/new', label: '모집 작성', icon: 'write', match: (p) => p.startsWith('/new') },
  { to: '/me/activity', label: '내 활동', icon: 'activity', match: (p) => p.startsWith('/me/activity') },
  { to: '/me', label: '내 정보', icon: 'user', match: (p) => p === '/me' || p === '/login' || p === '/signup' },
];

export function Brand({ size = 28 }: { size?: number }) {
  return (
    <Link to="/" className={s.brand} aria-label="미리 홈">
      <Logo size={size} />
    </Link>
  );
}

export function AppShell() {
  const { pathname } = useLocation();
  const { state: auth, displaySession: session, accountContentHidden, unreachable, retry } = useAuth();
  const { toast } = useToast();
  // 게시판은 비회원과 같은 공개 목록만 보여 주고 변경 요청이 없으므로 세션 확인 중에도 가리지 않는다.
  const maskMain = accountContentHidden && pathname !== '/';
  const authPage = pathname === '/login' || pathname === '/signup';

  return (
    <div className={s.shell}>
      {/* PC 좌측 고정 사이드바 */}
      <aside className={s.sidebar} aria-label="사이드바">
        <div className={s.sideTop}>
          <Brand size={32} />
        </div>
        <nav className={s.sideNav} aria-label="주요 메뉴">
          {NAV.map((n) => {
            const on = n.match(pathname);
            return (
              <NavLink key={n.to} to={n.to} className={`${s.sideLink} ${on ? s.sideOn : ''}`} end>
                <Icon name={n.icon} size={20} strokeWidth={on ? 2.1 : 1.75} />
                {n.label}
              </NavLink>
            );
          })}
        </nav>
        {/* 하단: 사용자 정보 (향후 테마 설정 자리 포함) */}
        <div className={s.sideBottom}>
          {!session && auth.status !== 'error' ? null : auth.status === 'authenticated' ? (
            <Link to="/me" inert={accountContentHidden} className={`${s.me} ${accountContentHidden ? mask.masked : ''}`}>
              <span className={s.avatar} aria-hidden>
                {auth.member.nickname.slice(0, 1)}
              </span>
              <span className={s.meText}>
                <b>{auth.member.nickname}</b>
                <span>{auth.member.email}</span>
              </span>
            </Link>
          ) : auth.status === 'error' ? (
            <div className={s.guest}>
              <p>로그인 상태를 확인하지 못했습니다.</p>
            </div>
          ) : (
            <div className={s.guest}>
              <p>로그인하면 주문을 담고 모집을 올릴 수 있습니다.</p>
              <Link to="/login" className={s.sideCta}>
                로그인
              </Link>
              <Link to="/signup" className={s.sideText}>
                처음이면 가입하기
              </Link>
            </div>
          )}
        </div>
      </aside>

      <main
        inert={maskMain}
        className={`${s.main} ${authPage ? s.mainAuth : ''} ${maskMain ? mask.masked : ''}`}>
        <Outlet />
      </main>

      <nav className={s.tabbar} aria-label="하단 메뉴">
        {NAV.map((n) => (
          <NavLink key={n.to} to={n.to} className={`${s.tab} ${n.match(pathname) ? s.tabOn : ''}`} end>
            <Icon name={n.icon} size={22} strokeWidth={n.match(pathname) ? 2.2 : 1.75} />
            <span>{n.label}</span>
          </NavLink>
        ))}
      </nav>

      {unreachable && (
        <div className={s.unreachable} role="status">
          <p>서버에 연결하지 못했습니다. 연결되면 보던 화면이 이어집니다.</p>
          <Button size="sm" variant="secondary" onClick={retry}>다시 시도</Button>
        </div>
      )}

      {toast && !accountContentHidden && auth.status !== 'restoring' && auth.status !== 'error' && (
        <div className={s.toast} role="status">
          {toast}
        </div>
      )}
    </div>
  );
}

/** 모바일 전용 상단 바 (PC에서는 상단 내비게이션이 대신한다) */
export function MobileHeader({
  title,
  back,
  right,
  brand = false,
}: {
  title?: ReactNode;
  back?: string | true;
  right?: ReactNode;
  brand?: boolean;
}) {
  const navigate = useNavigate();
  return (
    <div className={s.mheader}>
      {back ? (
        <button
          type="button"
          className={s.mback}
          aria-label="뒤로"
          onClick={() => (back === true ? navigate(-1) : navigate(back))}
        >
          <Icon name="back" size={22} />
        </button>
      ) : null}
      {brand ? <Brand /> : <h1 className={s.mtitle}>{title}</h1>}
      <div className={s.mright}>{right}</div>
    </div>
  );
}

/** 상세 화면 핵심 행동 바: 모바일은 탭 위 고정, PC는 요약 패널 안에 놓인다 */
export function ActionBar({ children, note }: { children: ReactNode; note?: ReactNode }) {
  return (
    <>
      <div className={s.actionSpacer} aria-hidden />
      <div className={s.actionbar}>
        {note && <div className={s.actionNote}>{note}</div>}
        <div className={s.actionRow}>{children}</div>
      </div>
    </>
  );
}
