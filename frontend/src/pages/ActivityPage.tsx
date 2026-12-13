/**
 * 내 활동: 작성한 모집·참여한 모집 × 진행 중·완료·취소 (활동 정책 4장)
 *
 * - 목록, 탭별 개수(`counts`), 내 주문 수량, 전달할 음료 없음은 모두 서버 응답을 그대로 쓴다. 화면에서 집계하지 않는다.
 *   담당자 본인 주문은 서버 정책대로 작성한 모집에만 나온다.
 * - 선택한 관계·탭은 주소(`?relation=&bucket=`)에 두어 새로고침·상세에서 돌아오기에도 유지한다.
 * - 탭을 바꾸면 첫 페이지부터 읽고 `hasNext`로 더 보기를 제어한다. 다시 읽을 때(탭 복귀)는 펼친 페이지 수만큼
 *   첫 페이지부터 다시 읽고, 페이지 사이에 항목이 이동해 생기는 중복은 ID로 거른다.
 * - 회원별 화면이므로 인증 세대가 바뀌면 조회 결과를 모두 버리고, 세션 확인 중에는 이전 회원의 목록·개수를 보여 주지 않는다.
 */
import { useEffect, useRef, useState } from 'react';
import { Link, useSearchParams } from 'react-router';
import { fetchMyActivity, type ActivityBucket, type ActivityRelation, type MyActivityItem, type MyActivityPage } from '../api/activity';
import { errorMessage, isAbortError } from '../api/client';
import { useApiQuery, useNow } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { AuthPending } from '../auth/routes';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { StatusChip } from '../components/status';
import { Button, Segmented, Tabs } from '../components/ui';
import { whenSeoul } from '../domain/time';
import L from './layout.module.css';
import s from './ActivityPage.module.css';

type Counts = MyActivityPage['counts'];

const RELATIONS: ActivityRelation[] = ['joined', 'hosted'];
const BUCKETS: ActivityBucket[] = ['ongoing', 'done', 'cancelled'];

/** 주소의 값이 없거나 잘못되면 기본값(참여한 모집·진행 중, 활동 정책 K1) */
const pick = <T extends string>(value: string | null, allowed: T[]): T => (allowed.includes(value as T) ? (value as T) : allowed[0]);

export function ActivityPage() {
  const { generation, displaySession } = useAuth();
  const [params, setParams] = useSearchParams();
  const relation = pick(params.get('relation'), RELATIONS);
  const bucket = pick(params.get('bucket'), BUCKETS);
  const [counts, setCounts] = useState<{ key: string; value: Counts } | null>(null);

  // 탭 복귀 확인 중에는 화면을 유지한다(스크롤·선택 보존). 계정이 바뀌면 displaySession이 비어 가린다.
  if (!displaySession) return <AuthPending title="내 활동" />;

  const select = (next: { relation?: ActivityRelation; bucket?: ActivityBucket }) =>
    setParams({ relation: next.relation ?? relation, bucket: next.bucket ?? bucket }, { replace: true });

  // 개수는 선택한 관계의 가장 최근 응답 값이다. 관계나 회원이 바뀌면 새 응답이 올 때까지 표시하지 않는다.
  const countsKey = `${relation}-${generation}`;
  const shown = counts?.key === countsKey ? counts.value : undefined;

  return (
    <>
      <MobileHeader title="내 활동" />
      <div className={`${L.page} ${L.narrow}`}>
        <header className={L.pageHead}>
          <h1 className={L.desktopOnly}>내 활동</h1>
          <Segmented
            label="작성 또는 참여"
            value={relation}
            onChange={(v) => select({ relation: v, bucket: 'ongoing' })}
            options={[
              { value: 'joined', label: '참여한 모집' },
              { value: 'hosted', label: '작성한 모집' },
            ]}
          />
        </header>

        <Tabs
          label="진행 상태"
          value={bucket}
          onChange={(v) => select({ bucket: v })}
          options={[
            { value: 'ongoing', label: '진행 중', count: shown?.ongoing },
            { value: 'done', label: '완료', count: shown?.done },
            { value: 'cancelled', label: '취소', count: shown?.cancelled },
          ]}
        />

        <ActivityList
          key={`${relation}-${bucket}-${generation}`}
          relation={relation}
          bucket={bucket}
          onCounts={(value) => setCounts({ key: countsKey, value })}
        />
      </div>
    </>
  );
}

interface ListData {
  items: MyActivityItem[];
  page: number;
  hasNext: boolean;
  counts: Counts;
}

function merge(prev: MyActivityItem[], next: MyActivityItem[]) {
  const seen = new Set(prev.map((r) => r.recruitmentId));
  return [...prev, ...next.filter((r) => !seen.has(r.recruitmentId))];
}

function ActivityList({ relation, bucket, onCounts }: { relation: ActivityRelation; bucket: ActivityBucket; onCounts: (counts: Counts) => void }) {
  const { session } = useAuth();
  const now = useNow();
  /** 펼친 페이지 수. 다시 읽을 때 이만큼 읽는다 */
  const pages = useRef(1);
  const onCountsRef = useRef(onCounts);
  onCountsRef.current = onCounts;

  const query = useApiQuery<ListData>(
    async (signal) => {
      let items: MyActivityItem[] = [];
      let page = 0;
      for (;;) {
        const res = await fetchMyActivity(relation, bucket, page, signal);
        items = merge(items, res.items);
        if (!res.hasNext || page + 1 >= pages.current) return { items, page: res.page, hasNext: res.hasNext, counts: res.counts };
        page += 1;
      }
    },
    [relation, bucket],
    { session, refetchOnVisible: true },
  );
  const data = query.data;

  useEffect(() => {
    if (data) onCountsRef.current(data.counts);
  }, [data]);

  const [more, setMore] = useState<{ loading: boolean; error: unknown }>({ loading: false, error: null });
  const moreCtl = useRef<AbortController | null>(null);
  const dataRef = useRef(data);
  dataRef.current = data;
  useEffect(() => () => moreCtl.current?.abort(), []);

  const loadMore = async () => {
    const base = data;
    if (!base?.hasNext || more.loading || query.loading || !session?.isCurrent()) return;
    const controller = new AbortController();
    moreCtl.current = controller;
    setMore({ loading: true, error: null });
    try {
      const res = await fetchMyActivity(relation, bucket, base.page + 1, controller.signal);
      // 그 사이 다시 읽은 결과가 있으면(탭 복귀) 오래된 목록에 덧붙이지 않는다.
      if (controller.signal.aborted || !session.isCurrent() || dataRef.current !== base) {
        setMore({ loading: false, error: null });
        return;
      }
      pages.current = res.page + 1;
      query.setData({ items: merge(base.items, res.items), page: res.page, hasNext: res.hasNext, counts: res.counts });
      setMore({ loading: false, error: null });
    } catch (error) {
      if (controller.signal.aborted || isAbortError(error)) return;
      setMore({ loading: false, error });
    }
  };

  if (!data) {
    if (query.error) {
      return (
        <div className={`${L.empty} ${s.emptyBox}`}>
          <Icon name="alert" size={28} />
          <h2>내 활동을 불러오지 못했습니다</h2>
          <p>{errorMessage(query.error)}</p>
          <Button variant="secondary" onClick={query.reload}>
            다시 시도
          </Button>
        </div>
      );
    }
    return (
      <div className={`${L.empty} ${s.emptyBox}`} role="status">
        <p>내 활동을 불러오는 중</p>
      </div>
    );
  }

  if (data.items.length === 0) {
    return (
      <div className={`${L.empty} ${s.emptyBox}`}>
        <h2>{bucket === 'ongoing' ? '진행 중인 모집이 없습니다' : bucket === 'done' ? '완료된 모집이 없습니다' : '취소된 모집이 없습니다'}</h2>
        <p>{relation === 'joined' ? '게시판에서 마감 전인 모집에 주문을 담아 보세요.' : '커피 사러 갈 때 모집을 올려 보세요.'}</p>
        <Button variant="secondary" to={relation === 'joined' ? '/' : '/new'}>
          {relation === 'joined' ? '게시판 보기' : '모집 작성'}
        </Button>
      </div>
    );
  }

  const error = more.error ?? query.error;
  return (
    <>
      <ul className={s.list}>
        {data.items.map((r) => (
          <li key={r.recruitmentId}>
            <Link className={s.row} to={`/r/${r.recruitmentId}`}>
              <div className={s.rowTop}>
                <StatusChip status={r.status} size="sm" label={r.status === 'COMPLETED' && r.nothingToDeliver ? '진행 종료' : undefined} />
                <span className={s.date}>{whenSeoul(r.deadlineAt, now)} 마감</span>
              </div>
              <p className={s.title}>{r.title}</p>
              <p className={s.meta}>
                {r.cafe.name}
                <span>{relation === 'hosted' ? `전체 ${r.orderedQuantity}잔 중 내 주문 ${r.myQuantity}잔` : `내 주문 ${r.myQuantity}잔`}</span>
              </p>
              <Icon name="chevron" size={18} className={s.chev} />
            </Link>
          </li>
        ))}
      </ul>
      {error ? (
        <p className={s.notice} role="alert">
          {errorMessage(error)}
        </p>
      ) : null}
      {data.hasNext && (
        <div className={s.more}>
          <Button variant="secondary" onClick={loadMore} disabled={more.loading} aria-busy={more.loading}>
            {more.loading ? '불러오는 중…' : '더 보기'}
          </Button>
        </div>
      )}
    </>
  );
}
