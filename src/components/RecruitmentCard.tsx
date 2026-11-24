import { Link } from 'react-router';
import { hm, minutesUntil, remainLabel, SOON_MINUTES, whenLabel } from '../domain/format';
import type { Recruitment } from '../domain/types';
import { Badge, CapacityCups, StatusChip, TimePair } from './status';
import s from './RecruitmentCard.module.css';

export function RecruitmentCard({ r, mine }: { r: Recruitment; mine?: string }) {
  const open = r.status === 'OPEN';
  const full = r.orderedQuantity >= r.maxQuantity;
  const left = minutesUntil(r.deadlineAt);
  const soon = open && left > 0 && left <= SOON_MINUTES;

  return (
    <Link to={`/r/${r.id}`} className={`${s.card} ${open ? '' : s.quiet}`}>
      <div className={s.top}>
        <div className={s.flags}>
          <StatusChip status={r.status} size="sm" />
          {soon && <Badge tone="soon">마감 임박</Badge>}
          {open && full && <Badge tone="full">정원 도달</Badge>}
          {mine && <Badge tone="mine">{mine}</Badge>}
          {open && <span className={`${s.left} ${soon ? s.leftSoon : ''}`}>{remainLabel(r.deadlineAt)}</span>}
        </div>
        <h3 className={s.title}>{r.title}</h3>
        <div className={s.route}>
          <span className={s.stop}>
            <i className={s.dotFrom} aria-hidden />
            <span className="visually-hidden">카페</span>
            {r.cafe}
          </span>
          <span className={s.stop}>
            <i className={s.dotTo} aria-hidden />
            <span className="visually-hidden">픽업 장소</span>
            {r.pickupPlace}
          </span>
        </div>
      </div>

      <div className={s.perf} aria-hidden />

      <div className={s.stub}>
        {open ? (
          <TimePair deadline={hm(r.deadlineAt)} back={hm(r.returnAt)} />
        ) : (
          <p className={s.pastTime}>
            {r.status === 'CANCELLED' ? '취소됨' : `마감 ${whenLabel(r.deadlineAt)}`}
            <span> 복귀 {hm(r.returnAt)}</span>
          </p>
        )}
        <div className={s.stubRight}>
          <CapacityCups ordered={r.orderedQuantity} max={r.maxQuantity} />
          <span className={s.host}>담당 {r.host.nickname}</span>
        </div>
      </div>
    </Link>
  );
}
