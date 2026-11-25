/**
 * 데모 전용 전환 스위치.
 * 일반 UI와 섞이지 않도록 경고 테이프 무늬·고정폭 서체·어두운 배경으로 구분한다.
 */
import { useState } from 'react';
import { useLocation, useNavigate } from 'react-router';
import { ANALYSIS_LABEL, ROLE_LABEL, STATUS_LABEL } from '../domain/labels';
import type { AnalysisState, RecruitmentStatus, Role } from '../domain/types';
import { DEMO_PRESETS, useDemo } from './DemoContext';
import s from './DemoSwitch.module.css';

const ROLES: Role[] = ['GUEST', 'MEMBER', 'PARTICIPANT', 'HOST'];
const STATUSES: RecruitmentStatus[] = ['OPEN', 'CLOSED', 'PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED', 'CANCELLED'];
const ANALYSES: AnalysisState[] = ['NOT_REGISTERED', 'READY', 'ANALYZING', 'DONE', 'FAILED'];

const SHORTCUTS = [
  { label: '게시판', path: '/' },
  { label: '모집 작성', path: '/new' },
  { label: '모집 수정 (참여자 있음)', path: '/new?edit=r-101' },
  { label: '내 활동', path: '/me/activity' },
  { label: '로그인', path: '/login' },
  { label: '회원가입', path: '/signup' },
  { label: '내 정보', path: '/me' },
];

export function DemoSwitch() {
  const demo = useDemo();
  const [open, setOpen] = useState(false);
  const navigate = useNavigate();
  const { pathname, search } = useLocation();

  const activePreset = DEMO_PRESETS.find(
    (p) => p.role === demo.role && p.status === demo.status && p.path === pathname,
  );

  return (
    <>
      <button
        type="button"
        className={s.trigger}
        onClick={() => setOpen((o) => !o)}
        aria-expanded={open}
        aria-controls="demo-panel"
      >
        <span className={s.triggerTape} aria-hidden />
        <span className={s.triggerText}>DEMO</span>
      </button>

      {open && (
        <>
          <div className={s.scrim} onClick={() => setOpen(false)} aria-hidden />
          <aside id="demo-panel" className={s.panel} aria-label="데모 전환 스위치">
            <div className={s.tape} aria-hidden />
            <header className={s.head}>
              <div>
                <p className={s.kicker}>PROTOTYPE ONLY</p>
                <h2>데모 전환</h2>
                <p className={s.sub}>화면 확인용 도구예요. 실제 서비스에는 없어요.</p>
              </div>
              <button type="button" className={s.close} onClick={() => setOpen(false)} aria-label="데모 전환 닫기">
                ×
              </button>
            </header>

            <div className={s.scroll}>
              <section className={s.group}>
                <h3>확인할 조합</h3>
                <ol className={s.presets}>
                  {DEMO_PRESETS.map((p, i) => (
                    <li key={p.id}>
                      <button
                        type="button"
                        className={activePreset?.id === p.id ? s.on : undefined}
                        onClick={() => {
                          demo.set({ role: p.role, status: p.status });
                          navigate(p.path);
                          setOpen(false);
                        }}
                      >
                        <span className={s.num}>{i + 1}</span>
                        {p.label}
                      </button>
                    </li>
                  ))}
                </ol>
              </section>

              <section className={s.group}>
                <h3>역할</h3>
                <div className={s.chips}>
                  {ROLES.map((r) => (
                    <button key={r} type="button" className={demo.role === r ? s.on : undefined} onClick={() => demo.set({ role: r })}>
                      {r}
                      <small>{ROLE_LABEL[r]}</small>
                    </button>
                  ))}
                </div>
              </section>

              <section className={s.group}>
                <h3>모집 상태 (상세·구매 화면)</h3>
                <div className={s.chips}>
                  <button type="button" className={demo.status === null ? s.on : undefined} onClick={() => demo.set({ status: null })}>
                    DATA
                    <small>예시 데이터 그대로</small>
                  </button>
                  {STATUSES.map((st) => (
                    <button key={st} type="button" className={demo.status === st ? s.on : undefined} onClick={() => demo.set({ status: st })}>
                      {st}
                      <small>{STATUS_LABEL[st]}</small>
                    </button>
                  ))}
                </div>
              </section>

              <section className={s.group}>
                <h3>AI 분석 상태 (영수증 모달)</h3>
                <div className={s.chips}>
                  {ANALYSES.map((a) => (
                    <button key={a} type="button" className={demo.analysis === a ? s.on : undefined} onClick={() => demo.set({ analysis: a })}>
                      {a}
                      <small>{ANALYSIS_LABEL[a]}</small>
                    </button>
                  ))}
                </div>
              </section>

              <section className={s.group}>
                <h3>화면 바로가기</h3>
                <div className={s.links}>
                  {SHORTCUTS.map((l) => (
                    <button
                      key={l.path}
                      type="button"
                      className={pathname + search === l.path ? s.on : undefined}
                      onClick={() => {
                        navigate(l.path);
                        setOpen(false);
                      }}
                    >
                      {l.label}
                    </button>
                  ))}
                </div>
              </section>
            </div>
          </aside>
        </>
      )}
    </>
  );
}
