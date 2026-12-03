import { useState } from 'react';
import { useNavigate } from 'react-router';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { StatusChip } from '../components/status';
import { Button, Segmented, Tabs } from '../components/ui';
import { useDemo } from '../demo/DemoContext';
import { whenLabel } from '../domain/format';
import type { ActivityRelation, RecruitmentStatus } from '../domain/types';
import { myActivity, recruitments } from '../mock/sampleData';
import { LoginRequired } from './NotFoundPage';
import { PendingFeature } from './PendingFeature';
import L from './layout.module.css';
import s from './ActivityPage.module.css';

type Bucket = 'ongoing' | 'done' | 'cancelled';

const bucketOf = (st: RecruitmentStatus): Bucket =>
  st === 'COMPLETED' ? 'done' : st === 'CANCELLED' ? 'cancelled' : 'ongoing';

/** 내 활동(F-6에서 GET /api/members/me/recruitments로 연결). 그 전에는 샘플 기록을 보여 주지 않는다. */
export function ActivityPage() {
  return (
    <PendingFeature
      title="내 활동"
      heading="내 활동은 준비 중이에요"
      message="작성하거나 참여한 모집 기록은 내 활동 연동(F-6) 이후에 보여요. 지금은 게시판에서 모집을 확인해 주세요."
    />
  );
}

/** 기존 프로토타입(샘플 데이터). F-6에서 실제 API로 옮긴다. */
export function ActivityPagePrototype() {
  const demo = useDemo();
  const navigate = useNavigate();
  const [relation, setRelation] = useState<ActivityRelation>('JOINED');
  const [bucket, setBucket] = useState<Bucket>('ongoing');

  if (demo.role === 'GUEST') {
    return <LoginRequired title="내 활동" message="작성하거나 참여한 모집을 다시 볼 수 있어요." />;
  }

  const rows = myActivity
    .filter((a) => a.relation === relation)
    .map((a) => ({ a, r: recruitments.find((r) => r.id === a.recruitmentId)! }))
    .filter((x) => x.r);
  const count = (b: Bucket) => rows.filter((x) => bucketOf(x.r.status) === b).length;
  const shown = rows.filter((x) => bucketOf(x.r.status) === bucket);

  return (
    <>
      <MobileHeader title="내 활동" />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <h1 className={L.desktopOnly}>내 활동</h1>
          <Segmented
            label="작성 또는 참여"
            value={relation}
            onChange={setRelation}
            options={[
              { value: 'JOINED', label: '참여한 모집' },
              { value: 'HOSTED', label: '작성한 모집' },
            ]}
          />
        </header>

        <Tabs
          label="진행 상태"
          value={bucket}
          onChange={setBucket}
          options={[
            { value: 'ongoing', label: '진행 중', count: count('ongoing') },
            { value: 'done', label: '완료', count: count('done') },
            { value: 'cancelled', label: '취소', count: count('cancelled') },
          ]}
        />

        {shown.length === 0 ? (
          <div className={`${L.empty} ${s.emptyBox}`}>
            <h2>{bucket === 'ongoing' ? '진행 중인 모집이 없어요' : bucket === 'done' ? '완료된 모집이 없어요' : '취소된 모집이 없어요'}</h2>
            <p>{relation === 'JOINED' ? '게시판에서 마감 전인 모집에 주문을 담아 보세요.' : '커피 사러 갈 때 모집을 올려 보세요.'}</p>
            <Button variant="secondary" to={relation === 'JOINED' ? '/' : '/new'}>
              {relation === 'JOINED' ? '게시판 보기' : '모집 작성'}
            </Button>
          </div>
        ) : (
          <ul className={s.list}>
            {shown.map(({ a, r }) => (
              <li key={r.id}>
                <button
                  type="button"
                  className={s.row}
                  onClick={() => {
                    demo.set({ role: a.relation === 'HOSTED' ? 'HOST' : 'PARTICIPANT', status: null });
                    navigate(`/r/${r.id}`);
                  }}
                >
                  <div className={s.rowTop}>
                    <StatusChip status={r.status} size="sm" label={r.completionType === 'NO_DRINKS' ? '진행 종료' : undefined} />
                    <span className={s.date}>{whenLabel(r.deadlineAt)} 마감</span>
                  </div>
                  <p className={s.title}>{r.title}</p>
                  <p className={s.meta}>
                    {r.cafe}
                    <span>{a.relation === 'HOSTED' ? `전체 ${r.orderedQuantity}잔 중 내 주문 ${a.myQuantity}잔` : `내 주문 ${a.myQuantity}잔`}</span>
                  </p>
                  <Icon name="chevron" size={18} className={s.chev} />
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </>
  );
}
