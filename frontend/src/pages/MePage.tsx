import { useNavigate } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { currentUser, myActivity } from '../mock/sampleData';
import { LoginRequired } from './NotFoundPage';
import L from './layout.module.css';
import s from './MePage.module.css';

export function MePage() {
  const demo = useDemo();
  const navigate = useNavigate();
  if (demo.role === 'GUEST') {
    return <LoginRequired title="내 정보" message="로그인하면 닉네임과 내 활동을 확인할 수 있어요." />;
  }
  const hosted = myActivity.filter((a) => a.relation === 'HOSTED').length;
  const joined = myActivity.filter((a) => a.relation === 'JOINED').length;

  return (
    <>
      <MobileHeader title="내 정보" />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <h1 className={L.desktopOnly}>내 정보</h1>
        </header>
        <section className={s.profile}>
          <span className={s.avatar} aria-hidden>
            {currentUser.nickname.slice(0, 1)}
          </span>
          <div>
            <p className={s.nickLabel}>닉네임</p>
            <p className={s.nick}>{currentUser.nickname}</p>
            <p className={s.email}>{currentUser.email}</p>
          </div>
        </section>
        <p className={s.note}>닉네임은 모집글과 픽업 장소에서 다른 사람에게 보여요. 이메일은 나만 볼 수 있어요.</p>

        <button type="button" className={s.row} onClick={() => navigate('/me/activity')}>
          <Icon name="activity" />
          <span>내 활동</span>
          <span className={s.rowMeta}>
            작성 {hosted}, 참여 {joined}
          </span>
          <Icon name="chevron" size={18} />
        </button>

        {/* 프로젝트 자료: public/presentations의 정적 HTML을 새 탭으로 연다(React로 재구현하지 않음). */}
        <section className={s.docs} aria-labelledby="project-docs-title">
          <h2 id="project-docs-title" className={s.sectionTitle}>
            프로젝트 자료
          </h2>
          <a
            className={s.row}
            href={`${import.meta.env.BASE_URL}presentations/midterm.html`}
            target="_blank"
            rel="noopener noreferrer"
          >
            <Icon name="board" />
            <span>중간발표 자료</span>
            <span className={s.rowMeta}>새 탭에서 열기</span>
            <Icon name="chevron" size={18} />
          </a>
        </section>

        <div className={s.logout}>
          <Button
            variant="secondary"
            icon="logout"
            block
            onClick={() => {
              demo.set({ role: 'GUEST' });
              demo.showToast('로그아웃했어요');
              navigate('/');
            }}
          >
            로그아웃
          </Button>
        </div>
      </div>
    </>
  );
}
