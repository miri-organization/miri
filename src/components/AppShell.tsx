import type { ReactNode } from 'react';
import { Link, NavLink, Outlet, useLocation, useNavigate } from 'react-router';
import { useDemo } from '../demo/DemoContext';
import { DemoSwitch } from '../demo/DemoSwitch';
import { currentUser } from '../mock/sampleData';
import { Icon, type IconName } from './Icon';
import s from './AppShell.module.css';

const NAV: { to: string; label: string; icon: IconName; match: (p: string) => boolean }[] = [
  { to: '/', label: '게시판', icon: 'board', match: (p) => p === '/' || p.startsWith('/r/') },
  { to: '/new', label: '모집 작성', icon: 'write', match: (p) => p.startsWith('/new') },
  { to: '/me/activity', label: '내 활동', icon: 'activity', match: (p) => p.startsWith('/me/activity') },
  { to: '/me', label: '내 정보', icon: 'user', match: (p) => p === '/me' || p === '/login' || p === '/signup' },
];

export function Brand({ compact = false }: { compact?: boolean }) {
  return (
    <Link to="/" className={s.brand} aria-label="미리 홈">
      <svg width="26" height="26" viewBox="0 0 32 32" aria-hidden>
        <rect width="32" height="32" rx="9" fill="var(--c-brand)" />
        <circle cx="16" cy="16" r="9" fill="none" stroke="#fff" strokeWidth="2.6" />
        <path d="M16 7v9h-9a9 9 0 0 0 9 9z" fill="var(--c-signal)" />
      </svg>
      {!compact && <span className={s.brandWord}>미리</span>}
    </Link>
  );
}

export function AppShell() {
  const { pathname } = useLocation();
  const { role, toast } = useDemo();
  const loggedIn = role !== 'GUEST';
  const authPage = pathname === '/login' || pathname === '/signup';

  return (
    <div className={s.shell}>
      <header className={s.topnav}>
        <div className={s.topnavInner}>
          <Brand />
          <nav className={s.topLinks} aria-label="주요 메뉴">
            {NAV.map((n) => (
              <NavLink key={n.to} to={n.to} className={n.match(pathname) ? s.topOn : undefined} end>
                {n.label}
              </NavLink>
            ))}
          </nav>
          <div className={s.topRight}>
            {loggedIn ? (
              <Link to="/me" className={s.me}>
                <span className={s.avatar} aria-hidden>
                  {currentUser.nickname.slice(0, 1)}
                </span>
                {currentUser.nickname}
              </Link>
            ) : (
              <>
                <Link to="/login" className={s.topText}>
                  로그인
                </Link>
                <Link to="/signup" className={s.topCta}>
                  가입하기
                </Link>
              </>
            )}
          </div>
        </div>
      </header>

      <main className={`${s.main} ${authPage ? s.mainAuth : ''}`}>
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

      {toast && (
        <div className={s.toast} role="status">
          {toast}
        </div>
      )}
      <DemoSwitch />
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
