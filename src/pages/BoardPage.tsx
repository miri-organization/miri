import { Link } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { RecruitmentCard } from '../components/RecruitmentCard';
import { Button } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { hm, minutesUntil, SOON_MINUTES } from '../domain/format';
import { recruitments, SERVICE_AREA } from '../mock/sampleData';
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
        <header className={L.pageHead}>
          <div>
            <h1>{SERVICE_AREA}에서 같이 시켜요</h1>
            <p>
              지금 모집 중인 공동 주문 {open.length}건. 마감 전에 주문을 담으면 담당자가 사서 픽업 장소로 가져와요.
            </p>
          </div>
          <span className={L.desktopOnly}>
            <Button icon="write" to={role === 'GUEST' ? '/login' : '/new'}>
              모집 작성
            </Button>
          </span>
        </header>

        {/* 마감 시간표: 가장 빨리 닫히는 모집부터 */}
        <section className={s.timetable} aria-label="마감 시간표">
          <h2 className={s.ttTitle}>마감 시간표</h2>
          <ol className={s.ttList}>
            {open.map((r) => {
              const left = minutesUntil(r.deadlineAt);
              const soon = left <= SOON_MINUTES;
              const full = r.orderedQuantity >= r.maxQuantity;
              return (
                <li key={r.id}>
                  <Link to={`/r/${r.id}`} className={`${s.ttItem} ${soon ? s.ttSoon : ''} ${full ? s.ttFull : ''}`}>
                    <span className={s.ttTime}>{hm(r.deadlineAt)}</span>
                    <span className={s.ttCafe}>{r.cafe.split(' ')[0]}</span>
                    <span className={s.ttLeft}>
                      {full ? '정원 도달' : `${r.maxQuantity - r.orderedQuantity}잔 남음`}
                    </span>
                  </Link>
                </li>
              );
            })}
          </ol>
        </section>

        <section aria-labelledby="open-h">
          <h2 id="open-h" className={s.groupTitle}>
            모집 중 <span>{open.length}</span>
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
