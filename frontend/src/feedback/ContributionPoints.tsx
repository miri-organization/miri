/**
 * 기여 포인트 표시(Task 10-F).
 *
 * - 내 정보: 사용 가능·예약 포인트. 포인트 기능이 없는 서버(조회 404 → null)에서는 카드를 그리지 않는다.
 * - 주문 시트: 결제 필수 모집에서 담당자가 아닌 회원의 새 주문에만 1P 예약을 안내한다(설계 §9).
 *   기존 주문 수정·재결제에는 보이지 않는다. 잔액이 부족하면 주문을 막는 이유를 함께 보여 준다.
 */
import type { ContributionPoints } from '../api/contribution';
import { INSUFFICIENT_POINTS_MESSAGE, POINTS_PER_ORDER, RESERVATION_DAYS } from '../api/contribution';
import { errorMessage } from '../api/client';
import type { QueryState } from '../api/useApiQuery';
import { Icon } from '../components/Icon';
import { Button, Callout } from '../components/ui';
import f from './feedback.module.css';

/** 내 정보의 기여 포인트 카드 */
export function MyContributionPoints({ query }: { query: QueryState<ContributionPoints | null> }) {
  const { data, error, loading, reload } = query;
  if (data === null) return null;
  return (
    <section className={f.block} aria-labelledby="contribution-points-title">
      <h2 id="contribution-points-title" className={f.blockTitle}>기여 포인트</h2>
      <div className={f.card}>
        {data ? (
          <dl className={f.figures}>
            <div><dt>사용 가능</dt><dd>{data.availablePoints}<small>P</small></dd></div>
            <div><dt>수령 확인 대기(예약)</dt><dd>{data.reservedPoints}<small>P</small></dd></div>
          </dl>
        ) : error ? (
          <div className={f.inlineAction}>
            <span>기여 포인트를 불러오지 못했어요. {errorMessage(error)}</span>
            <Button size="sm" variant="secondary" onClick={reload} disabled={loading}>다시 시도</Button>
          </div>
        ) : (
          <p className={f.pending} role="status">기여 포인트를 불러오고 있어요.</p>
        )}
        <p className={f.help}>
          사전 결제 모집에 처음 주문하면 {POINTS_PER_ORDER}P가 예약되고, 음료를 받았다고 확인하면 담당자에게 {POINTS_PER_ORDER}P가 적립돼요.
          주문을 철회하거나 구매되지 않으면, 또는 예약 {RESERVATION_DAYS}일 뒤에는 돌아와요. 현금·상품으로 바꾸거나 다른 사람에게 줄 수 없어요.
        </p>
      </div>
    </section>
  );
}

/**
 * 새 참여의 포인트 안내 상태. `null`이면 안내하지 않는다(결제 필수가 아님, 담당자·기존 참여자, 포인트 미배포 서버).
 * `short`이면 잔액이 부족해 새 주문을 막는다.
 */
export type OrderPointGuide =
  | { kind: 'ready'; points: ContributionPoints; short: boolean }
  | { kind: 'loading' }
  | { kind: 'error'; error: unknown; reload: () => void };

export function orderPointGuide(enabled: boolean, query: QueryState<ContributionPoints | null>): OrderPointGuide | null {
  if (!enabled || query.data === null) return null;
  if (query.data) return { kind: 'ready', points: query.data, short: query.data.availablePoints < POINTS_PER_ORDER };
  if (query.error) return { kind: 'error', error: query.error, reload: query.reload };
  return { kind: 'loading' };
}

/** 주문 시트(새 주문)의 1P 예약 안내 */
export function OrderPointNotice({ guide }: { guide: OrderPointGuide }) {
  if (guide.kind === 'loading') return <p className={f.pending} role="status">기여 포인트를 확인하고 있어요.</p>;
  if (guide.kind === 'error') {
    return (
      <Callout tone="warn" icon="alert" title="기여 포인트를 확인하지 못했어요"
        action={<Button size="sm" variant="secondary" onClick={guide.reload}>포인트 다시 확인</Button>}>
        주문을 저장하면 서버가 포인트를 다시 확인해요. {errorMessage(guide.error)}
      </Callout>
    );
  }
  if (guide.short) {
    return (
      <Callout tone="warn" icon="lock" title={`사용 가능한 기여 포인트가 ${guide.points.availablePoints}P예요`}>
        {INSUFFICIENT_POINTS_MESSAGE}
      </Callout>
    );
  }
  return (
    <p className={f.pointLine}>
      <Icon name="sparkle" size={16} />
      <span>
        이 주문을 저장하면 기여 포인트 <b>{POINTS_PER_ORDER}P</b>가 예약돼요(사용 가능 {guide.points.availablePoints}P).
        음료를 받았다고 확인하면 담당자에게 적립되고, 철회·미구매·{RESERVATION_DAYS}일 경과 때는 돌아와요.
      </span>
    </p>
  );
}
