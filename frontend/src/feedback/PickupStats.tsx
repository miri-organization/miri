/**
 * 픽업 실적 표시(Task 10-F). 확인된 제공·수령 횟수만 보이고 점수·등급·완료율로 바꾸지 않는다(설계 §3.2, 정책 05).
 *
 * - 내 정보: 내 제공·수령 횟수. 실적 기능이 없는 서버(404 → null)면 카드를 그리지 않는다.
 * - 모집 상세: 로그인 회원에게 담당자 닉네임 아래 요약 한 줄. 조회 중·실패·미배포면 줄을 그리지 않는다.
 */
import { errorMessage } from '../api/client';
import { hasPickupHistory, type PickupStats } from '../api/pickupStats';
import type { QueryState } from '../api/useApiQuery';
import { Icon } from '../components/Icon';
import { Button } from '../components/ui';
import f from './feedback.module.css';

const NO_HISTORY = '확인된 픽업 이력 없음';

/** 내 정보의 픽업 실적 카드 */
export function MyPickupStats({ query }: { query: QueryState<PickupStats | null> }) {
  const { data, error, loading, reload } = query;
  if (data === null) return null;
  return (
    <section className={f.block} aria-labelledby="pickup-stats-title">
      <h2 id="pickup-stats-title" className={f.blockTitle}>픽업 실적</h2>
      <div className={f.card}>
        {data ? (
          hasPickupHistory(data) ? (
            <dl className={f.figures}>
              <div><dt>담당자로 픽업 제공</dt><dd>{data.providedPickupCount}<small>회</small></dd></div>
              <div><dt>참여자로 음료 수령</dt><dd>{data.receivedPickupCount}<small>회</small></dd></div>
            </dl>
          ) : (
            <p className={f.empty}>{NO_HISTORY}</p>
          )
        ) : error ? (
          <div className={f.inlineAction}>
            <span>픽업 실적을 불러오지 못했어요. {errorMessage(error)}</span>
            <Button size="sm" variant="secondary" onClick={reload} disabled={loading}>다시 시도</Button>
          </div>
        ) : (
          <p className={f.pending} role="status">픽업 실적을 불러오고 있어요.</p>
        )}
        <p className={f.help}>사전 결제 모집에서 참여자가 음료를 받았다고 확인한 거래만 세요.</p>
      </div>
    </section>
  );
}

/** 모집 상세의 담당자 픽업 실적 한 줄 */
export function HostPickupSummary({ query }: { query: QueryState<PickupStats | null> }) {
  const stats = query.data;
  if (!stats) return null;
  return (
    <p className={f.hostStats}>
      <Icon name="hand" size={15} />
      <span>
        담당자 픽업 실적 ·{' '}
        {hasPickupHistory(stats) ? `제공 ${stats.providedPickupCount}회 · 수령 ${stats.receivedPickupCount}회` : NO_HISTORY}
      </span>
    </p>
  );
}
