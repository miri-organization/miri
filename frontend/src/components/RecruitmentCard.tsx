import { Link } from 'react-router';
import { hm, minutesUntil, remainLabel, SOON_MINUTES, whenLabel } from '../domain/format';
import type { Recruitment } from '../domain/types';
import { Icon } from './Icon';
import { Badge, CapacityMeter, StatusChip } from './status';
import s from './RecruitmentCard.module.css';

/**
 * 모집 카드: 정보 위계 = 제목·상태 → 카페 → 픽업 장소 → 남은 수량 → 마감·복귀 → 담당자
 * 배지는 최대 하나(마감 임박 우선)만 붙인다.
 */
export function RecruitmentCard({ r, mine }: { r: Recruitment; mine?: string }) {
  const open = r.status === 'OPEN';
  const full = r.orderedQuantity >= r.maxQuantity;
  const left = minutesUntil(r.deadlineAt);
  const soon = open && left > 0 && left <= SOON_MINUTES;
  const urgent = open && left > 0 && left <= 10;
  const warn = open && left > 10 && left <= 20;

  return (
    <Link to={`/r/${r.id}`} className={`${s.card} ${open ? '' : s.quiet}`}>
      <div className={s.head}>
        <StatusChip status={r.status} size="sm" />
        {soon ? <Badge tone="soon">마감 임박</Badge> : open && full ? <Badge tone="full">정원 도달</Badge> : null}
        {mine && <Badge tone="mine">{mine}</Badge>}
        {open && (
          <span className={`${s.left} ${urgent ? s.leftUrgent : warn ? s.leftWarn : ''}`}>
            {remainLabel(r.deadlineAt)}
          </span>
        )}
      </div>

      <h3 className={s.title}>{r.title}</h3>

      <ul className={s.places}>
        <li>
          <Icon name="cup" size={18} className={s.placeIcon} />
          <span className="visually-hidden">카페</span>
          <span className={s.cafe}>{r.cafe}</span>
        </li>
        <li>
          <Icon name="pin" size={18} className={s.placeIcon} />
          <span className="visually-hidden">픽업 장소</span>
          {r.pickupPlace}
        </li>
      </ul>

      <div className={s.meter}>
        <CapacityMeter ordered={r.orderedQuantity} max={r.maxQuantity} lead={open ? undefined : '주문 마감'} />
      </div>

      <div className={s.foot}>
        <span className={s.times}>
          {r.status === 'CANCELLED' ? (
            <span>취소된 모집</span>
          ) : (
            <>
              <span>
                마감 <b>{open ? hm(r.deadlineAt) : whenLabel(r.deadlineAt)}</b>
              </span>
              <span>
                복귀 <b>{hm(r.returnAt)}</b>
              </span>
            </>
          )}
        </span>
        <span className={s.host}>담당 {r.host.nickname}</span>
      </div>
    </Link>
  );
}