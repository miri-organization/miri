import { Link } from 'react-router';
import type { RecruitmentSummary } from '../api/recruitments';
import { minutesLeft, needsDeadlineCheck, remainText, SOON_MINUTES, urgencyOf, whenSeoul } from '../domain/time';
import { Icon } from './Icon';
import { Badge, CapacityMeter, StatusChip } from './status';
import s from './RecruitmentCard.module.css';

/**
 * 모집 카드: 정보 위계 = 제목·상태 → 카페 → 픽업 장소 → 남은 수량 → 마감·복귀 → 담당자
 * 배지는 최대 하나(마감 임박 우선)만 붙인다. 상태·수량은 서버 응답을 그대로 쓴다.
 */
export function RecruitmentCard({ r, now, mine }: { r: RecruitmentSummary; now: Date; mine?: string }) {
  const open = r.status === 'OPEN';
  const deadlinePending = needsDeadlineCheck(r, now);
  const full = r.remainingQuantity <= 0;
  const left = minutesLeft(r.deadlineAt, now);
  const soon = open && left > 0 && left <= SOON_MINUTES;
  const urgency = open ? urgencyOf(r.deadlineAt, now) : null;

  return (
    <Link to={`/r/${r.recruitmentId}`} className={`${s.card} ${open ? '' : s.quiet}`}>
      <div className={s.head}>
        {deadlinePending ? <Badge tone="soon">마감 상태 확인 필요</Badge> : <StatusChip status={r.status} size="sm" />}
        {!deadlinePending && (soon ? <Badge tone="soon">마감 임박</Badge> : open && full ? <Badge tone="full">정원 도달</Badge> : null)}
        {mine && <Badge tone="mine">{mine}</Badge>}
        {open && !deadlinePending && (
          <span className={`${s.left} ${urgency === 'urgent' ? s.leftUrgent : urgency === 'warn' ? s.leftWarn : ''}`}>
            {remainText(r.deadlineAt, now)}
          </span>
        )}
      </div>

      <h3 className={s.title}>{r.title}</h3>

      <ul className={s.places}>
        <li>
          <Icon name="cup" size={18} className={s.placeIcon} />
          <span className="visually-hidden">카페</span>
          <span className={s.cafe}>{r.cafe.name}</span>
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
              {/* 목록 응답에는 실제 마감 시각(closedAt)이 없으므로 마감 후에는 원래 정한 시각을 '예정 마감'으로 표시한다. */}
              <span>
                {open && !deadlinePending ? '마감' : '예정 마감'} <b>{whenSeoul(r.deadlineAt, now)}</b>
              </span>
              <span>
                복귀 <b>{whenSeoul(r.expectedReturnAt, now)}</b>
              </span>
            </>
          )}
        </span>
        <span className={s.host}>담당 {r.hostNickname}</span>
      </div>
    </Link>
  );
}
