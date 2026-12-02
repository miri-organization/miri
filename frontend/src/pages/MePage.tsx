import { useNavigate } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { LoginRequired } from './NotFoundPage';
import L from './layout.module.css';
import s from './MePage.module.css';

export function MePage() {
  const demo = useDemo();
  const navigate = useNavigate();
  if (demo.role === 'GUEST' || !demo.user) {
    return <LoginRequired title="내 정보" message="로그인하면 닉네임과 내 활동을 확인할 수 있어요." />;
  }

  const me = demo.user;
  const hosted = demo.recruitments.filter((r) => r.host.id === me.id).length;
  const joined = demo.recruitments.filter((r) => {
    if (r.host.id === me.id) return false;
    const orders = demo.ordersByRecruitment[r.id] ?? [];
    return orders.some((o) => o.member.id === me.id);
  }).length;

  return (
    <>
      <MobileHeader title="내 정보" />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <h1 className={L.desktopOnly}>내 정보</h1>
        </header>
        <section className={s.profile}>
          <span className={s.avatar} aria-hidden>
            {me.nickname.slice(0, 1)}
          </span>
          <div>
            <p className={s.nickLabel}>닉네임</p>
            <p className={s.nick}>{me.nickname}</p>
            <p className={s.email}>{me.email}</p>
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

        <div className={s.logout}>
          <Button
            variant="secondary"
            icon="logout"
            block
            onClick={() => {
              demo.logout();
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