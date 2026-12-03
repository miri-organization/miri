import { useCallback, useEffect, useRef, useState, type ReactNode } from 'react';
import { Link } from 'react-router';
import { errorMessage, isAbortError } from '../api/client';
import { fetchRecruitments, type RecruitmentScope, type RecruitmentSummary } from '../api/recruitments';
import { useAt, useNow, useOnVisible } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { AuthRecovery } from '../auth/routes';
import { MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { RecruitmentCard } from '../components/RecruitmentCard';
import { Button, Callout } from '../components/ui';
import { needsDeadlineCheck } from '../domain/time';
import L from './layout.module.css';
import s from './BoardPage.module.css';

interface ListState {
  items: RecruitmentSummary[];
  page: number;
  hasNext: boolean;
  loading: boolean;
  loadingMore: boolean;
  error: unknown;
}

const INITIAL: ListState = { items: [], page: -1, hasNext: false, loading: true, loadingMore: false, error: null };

/**
 * 공개 목록 한 구역. 서버 정렬(마감 시각 오름차순)과 `hasNext` 기반 더 보기를 쓴다.
 * 다시 읽을 때는 이미 펼친 페이지 수만큼 첫 페이지부터 다시 읽는다(페이지 사이에 마감이 지나 항목이 이동할 수 있음).
 */
function usePagedRecruitments(scope: RecruitmentScope, reloadKey: number) {
  const [state, setState] = useState<ListState>(INITIAL);
  const stateRef = useRef(state);
  stateRef.current = state;
  const more = useRef<AbortController | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    more.current?.abort();
    const pages = Math.max(1, stateRef.current.page + 1);
    setState((prev) => ({ ...prev, loading: true, loadingMore: false, error: null }));
    (async () => {
      const items: RecruitmentSummary[] = [];
      const seen = new Set<number>();
      let last = { page: 0, hasNext: false };
      for (let page = 0; page < pages; page++) {
        const res = await fetchRecruitments(scope, page, controller.signal);
        for (const r of res.items) if (!seen.has(r.recruitmentId)) (seen.add(r.recruitmentId), items.push(r));
        last = { page: res.page, hasNext: res.hasNext };
        if (!res.hasNext) break;
      }
      return { items, ...last };
    })().then(
      (res) => {
        if (controller.signal.aborted) return;
        setState({ items: res.items, page: res.page, hasNext: res.hasNext, loading: false, loadingMore: false, error: null });
      },
      (error: unknown) => {
        if (controller.signal.aborted || isAbortError(error)) return;
        setState((prev) => ({ ...prev, loading: false, error }));
      },
    );
    return () => controller.abort();
  }, [scope, reloadKey]);

  useEffect(() => () => more.current?.abort(), []);

  const loadMore = useCallback(() => {
    const cur = stateRef.current;
    if (cur.loading || cur.loadingMore || !cur.hasNext) return;
    const controller = new AbortController();
    more.current = controller;
    setState((prev) => ({ ...prev, loadingMore: true, error: null }));
    fetchRecruitments(scope, cur.page + 1, controller.signal).then(
      (res) =>
        setState((prev) => {
          // 페이지 사이에 항목이 이동해 중복될 수 있으므로 ID로 거른다.
          const seen = new Set(prev.items.map((r) => r.recruitmentId));
          return {
            ...prev,
            items: [...prev.items, ...res.items.filter((r) => !seen.has(r.recruitmentId))],
            page: res.page,
            hasNext: res.hasNext,
            loadingMore: false,
          };
        }),
      (error: unknown) => {
        if (controller.signal.aborted || isAbortError(error)) return;
        setState((prev) => ({ ...prev, loadingMore: false, error }));
      },
    );
  }, [scope]);

  return { ...state, loadMore };
}

type PagedList = ReturnType<typeof usePagedRecruitments>;

export function BoardPage() {
  const { state: auth } = useAuth();
  const [reloadKey, setReloadKey] = useState(0);
  const reload = useCallback(() => setReloadKey((k) => k + 1), []);
  const open = usePagedRecruitments('open', reloadKey);
  const ongoing = usePagedRecruitments('ongoing', reloadKey);

  // 보이는 모집 중 가장 먼저 마감되는 시각이 지나면 두 목록을 다시 읽는다(시간 마감은 서버가 판단).
  // 이미 지난 마감의 OPEN 응답(늦게 도착한 응답 등)이면 제한된 횟수만 다시 확인한다.
  const nextDeadline = open.items.reduce<string | null>(
    (min, r) => (r.status === 'OPEN' && (min === null || r.deadlineAt < min) ? r.deadlineAt : min),
    null,
  );
  const now = useNow(undefined, nextDeadline);
  const deadlinePending = open.items.some((r) => needsDeadlineCheck(r, now));
  useAt(nextDeadline, reload, open.items);
  // 다른 탭·다른 사람의 변경(수동 마감 등)은 탭으로 돌아올 때 반영한다.
  useOnVisible(reload);

  return (
    <>
      <MobileHeader
        brand
        right={
          auth.status === 'guest' ? (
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
            {/* 비로그인이면 작성 화면이 로그인 안내를 보여 주고, 로그인 후 작성 화면으로 돌아온다. */}
            <Button icon="write" size="lg" to="/new">
              모집 작성
            </Button>
          </span>
        </header>

        {auth.status === 'error' && <div className={s.notice}><AuthRecovery /></div>}

        <section aria-labelledby="open-h">
          <h2 id="open-h" className={s.groupTitle}>
            지금 모집 중 {!deadlinePending && !open.loading && !(open.error && open.items.length === 0) && <span>{countLabel(open)}</span>}
          </h2>
          {deadlinePending && (
            <div className={s.notice}>
              <Callout tone="warn" icon="clock" title="마감 상태를 확인해 주세요" action={
                <Button variant="secondary" onClick={reload} disabled={open.loading || ongoing.loading}>
                  모집 상태 다시 조회
                </Button>
              }>
                예정된 마감 시각이 지난 모집이 있어요.
              </Callout>
            </div>
          )}
          <ListBody
            list={open}
            now={now}
            onRetry={reload}
            empty={
              <>
                <Icon name="cup" size={28} />
                <h2>지금 모집 중인 공동 주문이 없어요</h2>
                <p>커피를 사러 갈 때 모집을 올려 보세요.</p>
                <Button to="/new" variant="secondary" icon="write">
                  모집 작성
                </Button>
              </>
            }
          />
        </section>

        <section aria-labelledby="ongoing-h" className={s.ongoing}>
          <h2 id="ongoing-h" className={s.groupTitle}>
            마감 후 진행 중 {!ongoing.loading && !(ongoing.error && ongoing.items.length === 0) && <span>{countLabel(ongoing)}</span>}
          </h2>
          <p className={s.groupNote}>주문을 더 받지 않는 모집이에요. 참여자는 내 활동에서 진행 상황을 볼 수 있어요.</p>
          <ListBody
            list={ongoing}
            now={now}
            onRetry={reload}
            empty={
              <>
                <Icon name="clock" size={28} />
                <h2>마감 후 진행 중인 모집이 없어요</h2>
              </>
            }
          />
        </section>
      </div>
    </>
  );
}

/** 전체 개수는 서버가 주지 않으므로 더 있으면 "+"를 붙인다 */
function countLabel(list: PagedList) {
  return `${list.items.length}${list.hasNext ? '+' : ''}`;
}

function ListBody({ list, now, onRetry, empty }: { list: PagedList; now: Date; onRetry: () => void; empty: ReactNode }) {
  if (list.loading && list.items.length === 0) {
    return (
      <div className={L.empty} role="status">
        <p>모집을 불러오고 있어요</p>
      </div>
    );
  }
  if (list.error && list.items.length === 0) {
    return (
      <div className={L.empty}>
        <Icon name="alert" size={28} />
        <h2>모집을 불러오지 못했어요</h2>
        <p>{errorMessage(list.error)}</p>
        <Button variant="secondary" onClick={onRetry}>
          다시 시도
        </Button>
      </div>
    );
  }
  if (list.items.length === 0) return <div className={L.empty}>{empty}</div>;
  return (
    <>
      <div className={s.grid}>
        {list.items.map((r) => (
          <RecruitmentCard key={r.recruitmentId} r={r} now={now} />
        ))}
      </div>
      {list.error && (
        <p className={s.groupNote} role="alert">
          {errorMessage(list.error)}
        </p>
      )}
      {list.hasNext && (
        <div className={s.more}>
          <Button variant="secondary" onClick={list.loadMore} disabled={list.loadingMore} aria-busy={list.loadingMore}>
            {list.loadingMore ? '불러오는 중…' : '더 보기'}
          </Button>
        </div>
      )}
    </>
  );
}
