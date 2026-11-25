import { Link } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { RecruitmentCard } from '../components/RecruitmentCard';
import { Button } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { recruitments } from '../mock/sampleData';
import L from './layout.module.css';
import s from './BoardPage.module.css';

const byDeadline = (a: { deadlineAt: string }, b: { deadlineAt: string }) =>
  new Date(a.deadlineAt).getTime() - new Date(b.deadlineAt).getTime();

export function BoardPage() {
  const { role } = useDemo();
  const open = recruitments.filter((r) => r.status === 'OPEN').sort(byDeadline);
  const ongoing = recruitments
    .filter((r) => r.status === 'CLOSED' || r.status === 'PURCHASING' || r.status === 'PURCHASE_CONFIRMED')
    .sort(byDeadline);

  return (
    <>
      <MobileHeader
        brand
        right={
          role === 'GUEST' ? (
            <Link to="/login" className={s.loginLink}>
              로그인
            </Link>
          ) : null
        }
      />
      <div className={L.page}>
        <header className={s.hero}>
          <div>
            <h1>커피 한 잔, 같이 시켜요.</h1>
            <p>가까운 사람들과 함께 주문하고 편하게 픽업하세요.</p>
          </div>
          <span className={L.desktopOnly}>
            <Button icon="write" size="lg" to={role === 'GUEST' ? '/login' : '/new'}>
              모집 작성
            </Button>
          </span>
        </header>

        <section aria-labelledby="open-h">
          <h2 id="open-h" className={s.groupTitle}>
            지금 모집 중 <span>{open.length}</span>
          </h2>
          <div className={s.grid}>
            {open.map((r) => (
              <RecruitmentCard key={r.id} r={r} mine={role !== 'GUEST' && r.host.id === 'u-me' ? '내 모집' : undefined} />
            ))}
          </div>
        </section>

        <section aria-labelledby="ongoing-h" className={s.ongoing}>
          <h2 id="ongoing-h" className={s.groupTitle}>
            마감 후 진행 중 <span>{ongoing.length}</span>
          </h2>
          <p className={s.groupNote}>주문을 더 받지 않는 모집이에요. 참여자는 내 활동에서 진행 상황을 볼 수 있어요.</p>
          <div className={s.grid}>
            {ongoing.map((r) => (
              <RecruitmentCard key={r.id} r={r} />
            ))}
          </div>
        </section>
      </div>
    </>
  );
}
