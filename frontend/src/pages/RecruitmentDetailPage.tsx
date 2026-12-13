import { useEffect, useRef, useState, type ReactNode, type RefObject } from 'react';
import { useLocation, useNavigate, useParams } from 'react-router';
import { ApiError, errorMessage, isAccountChanged } from '../api/client';
import { fetchContributionPoints, POINTS_PER_ORDER } from '../api/contribution';
import { fetchHostPickupStats } from '../api/pickupStats';
import { fetchHostOrders, fetchMyOrder, replaceMyOrder, withdrawMyOrder, type HostOrders, type MyOrder, type OrderLineRequest } from '../api/orders';
import { fetchMyPayment, fetchPaymentStatus, paymentErrorMessage, type MyPayment, type PaymentStatus } from '../api/payments';
import { completePickup, fetchPurchaseSheet, startPurchase, type PurchaseSheet } from '../api/purchase';
import { HostPaymentSection, StartGuide, useHostPaymentSync, type HostPaymentSync } from '../payment/HostPayment';
import { MyPaymentSection, useMyPaymentActions, type MyPaymentActions } from '../payment/MyPayment';
import { PaymentRequiredFlag, TestPaymentBadge } from '../payment/PaymentParts';
import { paymentStateLabel } from '../payment/labels';
import { HostSettlementSummary, MyPickupSection } from '../payment/Settlement';
import { orderPointGuide } from '../feedback/ContributionPoints';
import { HostPickupSummary } from '../feedback/PickupStats';
import { ParticipantTradeReport, TradeReportButton } from '../feedback/TradeReport';
import { NOTICE_EDITOR_ID, PickupBoard } from '../feedback/PickupBoard';
import type { PayReturnState } from './PaymentReturnPage';
import {
  cancelRecruitment,
  changeExpectedReturn,
  closeRecruitment,
  fetchRecruitment,
  parseRecruitmentId,
  saveNotice,
  type RecruitmentDetail,
} from '../api/recruitments';
import { useApiQuery, useAt, useNow, type QueryState } from '../api/useApiQuery';
import { useAuth, type AuthState } from '../auth/AuthContext';
import { AuthPending, AuthRecovery } from '../auth/routes';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Badge, CapacityMeter, StatusChip, StepProgress, TimePair } from '../components/status';
import { useToast } from '../components/toast';
import { Button, Callout, Field, InfoRow, Section } from '../components/ui';
import { won } from '../domain/format';
import { STATUS_LABEL } from '../domain/labels';
import { addHours, isHm, hmSeoul, minutesLeft, needsDeadlineCheck, nextOccurrence, remainText, SOON_MINUTES, toSeoulIso, whenSeoul } from '../domain/time';
import type { RecruitmentStatus, Role } from '../domain/types';
import { NotFoundPage } from './NotFoundPage';
import { HostOrderSection, MyOrderSection } from './OrderSummary';
import { OrderSheet } from './OrderSheet';
import L from './layout.module.css';
import s from './RecruitmentDetailPage.module.css';

type SheetKind = null | 'order' | 'cancel' | 'close' | 'start' | 'pickup' | 'withdraw' | 'return';
type ManagementSheet = Exclude<SheetKind, 'order' | 'withdraw'>;

/** 종료 전(공지·복귀 시각을 바꿀 수 있는 상태) */
const isActive = (st: RecruitmentStatus) => st !== 'COMPLETED' && st !== 'CANCELLED';

export function RecruitmentDetailPage() {
  const { id: param } = useParams();
  const id = parseRecruitmentId(param);
  if (id === null) return <NotFoundPage />;
  return <RecruitmentDetailRoute key={id} id={id} />;
}

type ConfirmedAuth = Extract<AuthState, { status: 'authenticated' | 'guest' }>;

function RecruitmentDetailRoute({ id }: { id: number }) {
  const { state: auth, generation } = useAuth();
  // 회원이 바뀌어 상세를 새로 읽더라도 같은 모집의 재확인 횟수는 유지한다.
  const authAttempts = useRef(0);
  if (auth.status === 'restoring') return <AuthPending title="모집 상세" back="/" />;
  if (auth.status === 'error') {
    return (
      <>
        <MobileHeader back="/" title="모집 상세" />
        <div className={`${L.page} ${L.narrow}`}>
          <AuthRecovery />
        </div>
      </>
    );
  }
  return <RecruitmentDetailView key={generation} id={id} auth={auth} authAttempts={authAttempts} />;
}

function RecruitmentDetailView({ id, auth, authAttempts }: { id: number; auth: ConfirmedAuth; authAttempts: RefObject<number> }) {
  const { session, displaySession, verifySession } = useAuth();
  const { showToast } = useToast();
  const [sheet, setSheet] = useState<SheetKind>(null);
  const draft = useRef<{ recruitment: RecruitmentDetail; order: MyOrder | null }>(null);
  const query = useApiQuery((signal) => fetchRecruitment(id, signal), [id], { session, refetchOnVisible: true });
  const r = query.data;
  const deadline = r?.status === 'OPEN' ? r.deadlineAt : null;
  const now = useNow(undefined, deadline);
  const deadlinePending = r ? needsDeadlineCheck(r, now) : false;
  // 화면을 연 채 마감 시각이 지나면 서버의 논리 상태를 다시 읽는다.
  // 마감 전에 출발한 OPEN 응답이 마감 뒤에 도착해도 제한된 횟수만 다시 확인한다.
  useAt(deadline, query.reload, r);
  const reconciling = useAuthReconcile(query, auth, authAttempts);
  const memberCanRead = session?.memberId != null && Boolean(r && r.viewerRole !== 'GUEST') && !reconciling;
  // 구매 확정 뒤에만 본인 구매 결과가 오므로 모집 상태가 바뀌면 내 주문을 다시 읽는다.
  const myOrder = useApiQuery((signal) => fetchMyOrder(id, signal), [id, r?.status], { session, enabled: memberCanRead, refetchOnVisible: true });
  const hostOrders = useApiQuery((signal) => fetchHostOrders(id, signal), [id], {
    session, enabled: memberCanRead && r?.viewerRole === 'HOST' && !query.loading && !query.error,
  });
  // 픽업 완료 문구(전달할 음료 없음)는 담당자 구매 시트로 판단한다.
  const hostSheet = useApiQuery((signal) => fetchPurchaseSheet(id, signal), [id, r?.status], {
    session, enabled: memberCanRead && r?.viewerRole === 'HOST' && (r.status === 'PURCHASE_CONFIRMED' || r.status === 'COMPLETED') && !query.loading,
  });
  // ── 결제 필수 모집(Task 9). 결제가 없는 모집·서버에서는 조회하지 않고 기존 화면 그대로다 ──
  const paymentRequired = r?.paymentRequired === true;
  const location = useLocation();
  const navigate = useNavigate();
  // 결제창 복귀 화면이 넘긴 일회성 안내. 읽은 뒤 history에서 지워 새로고침·뒤로 가기에 다시 보이지 않게 한다.
  const [payNotice] = useState(() => (location.state as PayReturnState | null)?.payNotice ?? null);
  useEffect(() => {
    if ((location.state as PayReturnState | null)?.payNotice) navigate(location.pathname + location.search, { replace: true, state: null });
    // 처음 한 번만 지운다.
  }, []);
  const myPayment = useApiQuery((signal) => fetchMyPayment(id, signal), [id, r?.status], {
    session, enabled: memberCanRead && paymentRequired && r?.viewerRole === 'PARTICIPANT', refetchOnVisible: true,
  });
  const hostPayment = useApiQuery((signal) => fetchPaymentStatus(id, signal), [id, r?.status], {
    session, enabled: memberCanRead && paymentRequired && r?.viewerRole === 'HOST', refetchOnVisible: true,
  });
  const payActions = useMyPaymentActions({
    id, r, payment: myPayment, order: myOrder.data, initialNotice: payNotice,
    onStale: () => { query.reload(); myOrder.reload(); },
  });
  const hostSync = useHostPaymentSync({ id, status: hostPayment, onStale: () => { query.reload(); hostOrders.reload(); } });
  const participantPayment = paymentRequired && r?.viewerRole === 'PARTICIPANT';
  // 유효 결제·승인 확인 중·결제 취소 처리 중이면 서버가 주문을 잠근다(409 ORDER_LOCKED_BY_PAYMENT). 화면도 같은 기준으로 막는다.
  const orderLocked = participantPayment && myPayment.data?.orderLocked === true;
  // 결제 상태를 아직 모르면 주문 변경을 열지 않는다. 조회가 실패하면 서버의 잠금 검사에 맡긴다.
  const paymentUnknown = participantPayment && myPayment.data === undefined && !myPayment.error;
  // ── 기여 포인트(Task 10-1). 결제 필수 모집에서 담당자가 아닌 회원의 새 참여에만 1P 예약을 안내한다 ──
  // 철회하면 역할이 MEMBER로 바뀌어 조회가 다시 켜지므로 돌려받은 포인트가 반영된다. 포인트 미배포 서버(null)는 안내하지 않는다.
  const pointsApply = memberCanRead && paymentRequired && r?.viewerRole === 'MEMBER';
  const points = useApiQuery((signal) => fetchContributionPoints(signal), [id], { session, enabled: pointsApply, refetchOnVisible: true });
  const pointGuide = orderPointGuide(pointsApply, points);
  const pointsShort = pointGuide?.kind === 'ready' && pointGuide.short;
  // ── 담당자 픽업 실적(Task 10-2). 로그인 회원에게만 조회한다(게스트는 호출하지 않음) ──
  const hostStats = useApiQuery((signal) => fetchHostPickupStats(id, signal), [id], { session, enabled: memberCanRead, refetchOnVisible: true });

  const checkedDenial = useRef(false);
  const orderInFlight = useRef(false);
  const viewMounted = useRef(false);
  const [withdrawError, setWithdrawError] = useState<unknown>(null);
  const [withdrawing, setWithdrawing] = useState(false);
  const orderSheet = sheet === 'order' || sheet === 'withdraw';

  useEffect(() => {
    if (!session?.isCurrent()) return;
    if (hostOrders.data && !hostOrders.error && !hostOrders.loading) checkedDenial.current = false;
    if (!checkedDenial.current && hostOrders.error instanceof ApiError && hostOrders.error.status === 403) {
      checkedDenial.current = true;
      verifySession();
    }
  }, [hostOrders.data, hostOrders.error, hostOrders.loading, session, verifySession]);

  useEffect(() => {
    viewMounted.current = true;
    return () => { viewMounted.current = false; };
  }, []);

  useEffect(() => {
    if (sheet && sheet !== 'cancel' && (deadlinePending || (orderSheet && ((r && r.status !== 'OPEN') || reconciling)))) {
      draft.current = null;
      setSheet(null);
    }
  }, [deadlinePending, orderSheet, r, reconciling, sheet]);

  const orderInconsistent = Boolean(r && ((r.viewerRole === 'PARTICIPANT' && myOrder.data === null) || (r.viewerRole === 'MEMBER' && Boolean(myOrder.data))
    || (myOrder.data?.totalQuantity ?? 0) > r.orderedQuantity));
  const orderBlocked = deadlinePending || query.loading || Boolean(query.error) || !memberCanRead || myOrder.loading || Boolean(myOrder.error)
    || myOrder.data === undefined || orderInconsistent || orderLocked || paymentUnknown;

  /** 변경 응답을 바로 반영하거나, 상태가 바뀌었을 수 있는 오류면 다시 읽는다 */
  const onUpdated = (next: RecruitmentDetail, message: string) => {
    if (!session?.isCurrent()) return;
    query.setData(next);
    showToast(message);
  };

  const refreshOrders = () => {
    query.reload();
    myOrder.reload();
    if (r?.viewerRole === 'HOST') hostOrders.reload();
    if (participantPayment) myPayment.reload();
    if (paymentRequired && r?.viewerRole === 'HOST') hostPayment.reload();
    // 포인트 부족(409)·네트워크 오류 뒤에는 잔액도 다시 읽는다.
    if (pointsApply) points.reload();
  };

  const openSheet = (kind: SheetKind) => {
    if (kind === 'order') {
      if (!r || myOrder.data === undefined || orderBlocked || !session?.isCurrent()) return;
      draft.current = { recruitment: r, order: myOrder.data };
    } else {
      draft.current = null;
    }
    setWithdrawError(null);
    setSheet(kind);
  };

  const commitOrder = async (items?: OrderLineRequest[]) => {
    if (orderInFlight.current) return;
    if (!r || !session?.isCurrent() || orderBlocked || r.status !== 'OPEN' || needsDeadlineCheck(r, new Date())) {
      throw new ApiError(0, 'ORDER_STATE_UNVERIFIED', '최신 모집과 주문 상태를 확인한 뒤 다시 시도해 주세요.');
    }
    orderInFlight.current = true;
    // 새 참여가 포인트 적용 대상이면 서버가 1P를 예약한다(부족하면 409로 저장되지 않음).
    const reserving = Boolean(items) && pointGuide?.kind === 'ready';
    try {
      let next: MyOrder | null = null;
      if (items) next = await replaceMyOrder(id, items);
      else await withdrawMyOrder(id);
      if (!viewMounted.current || !session.isCurrent()) return;
      myOrder.setData(next);
      query.reload();
      if (r.viewerRole === 'HOST') hostOrders.reload();
      openSheet(null);
      showToast(items ? (reserving ? `주문을 저장했어요. 기여 포인트 ${POINTS_PER_ORDER}P를 예약했어요` : '주문을 저장했어요') : '주문을 철회했어요');
    } catch (error) {
      if (viewMounted.current && session.isCurrent()) {
        if (shouldReload(error) || error instanceof ApiError && (error.isNetworkError || error.status >= 500)) refreshOrders();
        if (error instanceof ApiError && error.code === 'RECRUITMENT_NOT_OPEN') showToast(errorMessage(error));
      }
      throw error;
    } finally {
      orderInFlight.current = false;
    }
  };

  const confirmWithdraw = async () => {
    if (orderInFlight.current) return;
    setWithdrawing(true);
    setWithdrawError(null);
    try {
      await commitOrder();
    } catch (error) {
      setWithdrawError(error);
    } finally {
      setWithdrawing(false);
    }
  };

  // 확인 중에는 시트를 렌더링하지 않는다. 같은 세대가 확인되면 기존 초안을 이어서 쓸 수 있다.
  const started = draft.current;
  const editable = Boolean(session && r?.status === 'OPEN' && !reconciling && !deadlinePending && memberCanRead && myOrder.data !== undefined);
  const editor = sheet === 'order' && started && (
    <OrderSheet open={editable} cafe={(r ?? started.recruitment).cafe}
      order={myOrder.data === undefined ? started.order : myOrder.data}
      orderedQuantity={(r ?? started.recruitment).orderedQuantity} maxQuantity={(r ?? started.recruitment).maxQuantity}
      blocked={orderBlocked} pointGuide={pointGuide} onClose={() => openSheet(null)} onWithdraw={() => openSheet('withdraw')} onSubmit={commitOrder} />
  );

  // 탭 복귀 확인 중에는 같은 회원의 화면을 유지한다(스크롤·입력 보존). 계정 전환·권한 재확인 때는 가린다.
  if (!displaySession || reconciling) return <>{editor}<AuthPending title="모집 상세" back="/" /></>;
  if (!r) {
    if (query.error instanceof ApiError && query.error.code === 'RECRUITMENT_NOT_FOUND') return <NotFoundPage />;
    return (
      <>
        {editor}
        <MobileHeader back="/" title="모집 상세" />
        <div className={`${L.page} ${L.narrow}`}>
          {query.error ? (
            <div className={L.empty}>
              <Icon name="alert" size={28} />
              <h2>모집을 불러오지 못했어요</h2>
              <p>{errorMessage(query.error)}</p>
              <Button variant="secondary" onClick={query.reload}>
                다시 시도
              </Button>
            </div>
          ) : (
            <div className={L.empty} role="status">
              <p>모집을 불러오고 있어요</p>
            </div>
          )}
        </div>
      </>
    );
  }

  const status = r.status;
  const role = r.viewerRole;
  const full = r.remainingQuantity <= 0;
  const managementSheet = sheet === 'order' || sheet === 'withdraw' || (deadlinePending && sheet !== 'cancel') ? null : sheet;
  const soon = status === 'OPEN' && minutesLeft(r.deadlineAt, now) <= SOON_MINUTES;
  const cancelledFrom: RecruitmentStatus = r.purchaseStartedAt ? 'PURCHASING' : r.closedAt ? 'CLOSED' : 'OPEN';
  const resultFirst = (role === 'PARTICIPANT' || role === 'HOST') && (status === 'PURCHASE_CONFIRMED' || status === 'COMPLETED' || status === 'CANCELLED');

  return (
    <>
      {editor}
      <MobileHeader back="/" title={deadlinePending ? '마감 상태 확인' : STATUS_LABEL[status]} />
      <div className={`${L.page} ${L.detail}`}>
        <div className={`${L.split} ${resultFirst ? L.asideLast : ''}`}>
          {/* ── 머리: 제목과 진행 단계 ── */}
          <div className={L.splitHead}>
            <header className={s.head}>
              <div className={s.flags}>
                {deadlinePending ? <Badge tone="soon">확인 필요</Badge> : <StatusChip status={status} />}
                {!deadlinePending && (soon ? <Badge tone="soon">마감 임박</Badge> : status === 'OPEN' && full ? <Badge tone="full">정원 도달</Badge> : null)}
                {role === 'HOST' && <Badge tone="mine">내가 담당</Badge>}
                {role === 'PARTICIPANT' && <Badge tone="mine">참여 중</Badge>}
                {paymentRequired && <PaymentRequiredFlag />}
              </div>
              <h1 className={s.title}>{r.title}</h1>
              <p className={s.byline}>
                담당 <b>{r.hostNickname}</b>
                <span className={s.sep} aria-hidden />
                {whenSeoul(r.createdAt, now)} 작성
              </p>
              <HostPickupSummary query={hostStats} />
            </header>
            {deadlinePending ? (
              <Callout tone="warn" icon="clock" title="마감 상태를 확인해 주세요" action={
                <Button variant="secondary" onClick={query.reload} disabled={query.loading} aria-busy={query.loading}>
                  모집 상태 다시 조회
                </Button>
              }>
                {query.error ? errorMessage(query.error) : '예정된 마감 시각이 지났어요.'}
              </Callout>
            ) : (
              <div className={s.runCard}>
                <StepProgress status={status} cancelledFrom={cancelledFrom} caption={runCaption(r, role, now)} />
              </div>
            )}
            {/* 픽업 장소·예상 복귀·관계자 공지(Task 10-4). 공지를 받을 수 있는 담당자·참여자에게만 */}
            {!deadlinePending && (role === 'HOST' || role === 'PARTICIPANT') && (
              <PickupBoard r={r} now={now} editable={role === 'HOST' && isActive(status)}
                refreshing={query.loading} onRefresh={refreshOrders} onChangeReturn={() => openSheet('return')} />
            )}
            {!deadlinePending && (Boolean(query.error) || orderInconsistent) && (
              <Callout tone="warn" icon="alert" title="최신 모집과 주문 상태를 확인해 주세요"
                action={<Button variant="secondary" disabled={query.loading} onClick={refreshOrders}>모집 상태 다시 조회</Button>}>
                {query.error ? errorMessage(query.error) : '조회한 모집과 내 주문 정보가 달라요.'}
              </Callout>
            )}
          </div>

          {/* ── 요약 패널 (PC 오른쪽 고정) ── */}
          <aside className={L.splitAside}>
            <SummaryPanel r={r} now={now} deadlinePending={deadlinePending} />
            <DetailActions r={r} role={role} full={full} deadlinePending={deadlinePending} orderBlocked={orderBlocked} onOpen={openSheet}
              pickupReady={!hostSheet.loading} pointsShort={pointsShort}
              pay={participantPayment ? { actions: payActions, payment: myPayment.data, expectedAmount: myOrder.data?.expectedAmount ?? null } : undefined} />
          </aside>

          {/* ── 본문: 역할별 섹션 ── */}
          <div className={L.splitBody}>
            <RoleSections r={r} role={role} now={now} deadlinePending={deadlinePending} orderBlocked={orderBlocked}
              myOrder={myOrder} hostOrders={query.loading ? { ...hostOrders, loading: true } : hostOrders}
              onOpen={openSheet} onUpdated={onUpdated} onStale={query.reload} onReceived={hostStats.reload}
              payment={paymentRequired ? { mine: myPayment, actions: payActions, host: hostPayment, hostSync } : undefined} />
          </div>
        </div>
      </div>

      <ActionSheets
        // 열 때마다 입력값(취소 사유, 복귀 시각)을 최신 상세로 다시 시작한다.
        key={`${sheet ?? 'none'}-${r.expectedReturnAt}`}
        kind={managementSheet}
        onClose={() => setSheet(null)}
        r={r}
        now={now}
        onUpdated={onUpdated}
        onStale={query.reload}
        onToast={(message) => showToast(message)}
        hostSheet={hostSheet.data}
        payment={paymentRequired && role === 'HOST' ? { status: hostPayment.data, loading: hostPayment.loading, sync: hostSync, reload: hostPayment.reload } : undefined}
      />
      {sheet === 'withdraw' && status === 'OPEN' && !deadlinePending && (
        <Sheet open title="주문을 철회할까요?" onClose={() => { if (!withdrawing) setSheet(null); }}
          footer={<>
            {Boolean(withdrawError) && <Callout tone="danger" icon="alert">{errorMessage(withdrawError)}</Callout>}
            <Button block size="lg" variant="danger" disabled={orderBlocked || withdrawing || !myOrder.data}
              aria-busy={withdrawing} onClick={() => void confirmWithdraw()}>주문 철회</Button>
          </>}>
          <p className={s.sheetText}>내 주문의 모든 품목이 지워져요. 마감 전이면 다시 주문할 수 있어요.</p>
        </Sheet>
      )}
    </>
  );
}

/** 서버 재시작·만료 시 같은 화면에서 재조정을 시도하는 최대 횟수 */
const RECONCILE_LIMIT = 2;

/**
 * 공개 상세의 viewerRole과 인증 셸이 어긋나면(서버 재시작·세션 만료·다른 탭 전환) 세션을 다시 확인한다.
 * 회원이 바뀌면 인증 셸이 갱신되고 상세도 새 회원으로 다시 읽힌다(F-2 인증 세대·계정 경계 유지).
 * 바뀌지 않았으면 상세를 한 번 더 읽는다. 두 번째 확인 뒤에도 어긋나면 인증 확인 실패로 전환한다.
 */
function useAuthReconcile(
  { data: r, loading, error, reload }: QueryState<RecruitmentDetail>,
  auth: ConfirmedAuth,
  tries: RefObject<number>,
) {
  const { revalidate, markUnverified } = useAuth();
  const [pending, setPending] = useState(false);
  const handled = useRef<RecruitmentDetail | null>(null);
  const mismatch = Boolean(r && (r.viewerRole === 'GUEST') !== (auth.status === 'guest'));

  useEffect(() => {
    if (!r || !mismatch || loading || pending) return;
    if (tries.current >= RECONCILE_LIMIT) {
      if (handled.current !== r || error) markUnverified(auth);
      return;
    }
    if (handled.current === r && !error) return;
    handled.current = r;
    tries.current += 1;
    setPending(true);
    // 응답이 와서 화면이 바뀌어도(정리 함수가 불려도) 확인 중 표시는 반드시 끈다.
    void revalidate()
      .then((changed) => {
        if (!changed) reload();
      })
      .finally(() => setPending(false));
  }, [auth, error, loading, markUnverified, mismatch, pending, r, reload, revalidate, tries]);

  return mismatch;
}

function runCaption(r: RecruitmentDetail, role: Role, now: Date): string {
  switch (r.status) {
    case 'OPEN':
      return `${whenSeoul(r.deadlineAt, now)}에 주문을 마감해요. ${remainText(r.deadlineAt, now)}`;
    case 'CLOSED':
      return role === 'HOST' ? '사전 주문이 확정됐어요. 카페에 도착하면 구매를 시작하세요.' : '주문이 마감됐어요. 담당자가 곧 구매를 시작해요.';
    case 'PURCHASING':
      return role === 'HOST' ? '구매 결과와 요청 금액을 정리한 뒤 확정하세요.' : '담당자가 카페에서 구매하고 있어요.';
    case 'PURCHASE_CONFIRMED':
      return `구매 결과가 확정됐어요. ${whenSeoul(r.expectedReturnAt, now)}쯤 픽업 장소로 와 주세요.`;
    case 'COMPLETED':
      return '담당자가 진행을 마쳤어요.';
    case 'CANCELLED':
      return '담당자가 모집을 취소했어요.';
  }
}

// ── 요약 패널 ──────────────────────────────────────
function SummaryPanel({ r, now, deadlinePending }: { r: RecruitmentDetail; now: Date; deadlinePending: boolean }) {
  const open = r.status === 'OPEN';
  return (
    <div className={s.summary}>
      <div className={s.sumCap}>
        <CapacityMeter ordered={r.orderedQuantity} max={r.maxQuantity} size="lg" lead={open ? undefined : '주문 수량 확정'} />
        {open && !deadlinePending && r.remainingQuantity <= 0 && <p className={s.sumCapText}>수량을 줄이는 수정은 할 수 있어요.</p>}
      </div>
      <div className={s.sumTimes}>
        {/* 마감 후에는 실제 마감 시각(수동 마감은 closedAt, 시간 마감은 deadlineAt과 같음)을 보여 준다. */}
        <TimePair
          deadline={whenSeoul(open ? r.deadlineAt : (r.closedAt ?? r.deadlineAt), now)}
          deadlineLabel={deadlinePending ? '예정 마감' : open ? '모집 마감' : '마감'}
          back={whenSeoul(r.expectedReturnAt, now)}
          size="lg"
          muted={!open}
        />
        {open && !deadlinePending && (
          <p className={s.sumLeft}>
            <Icon name="clock" size={15} /> 마감까지 {remainText(r.deadlineAt, now)}
          </p>
        )}
      </div>
      <div className={s.sumInfo}>
        <InfoRow icon="cup" label="카페">
          {r.cafe.name}
          {!r.cafe.active && ' (판매 중단)'}
        </InfoRow>
        <InfoRow icon="pin" label="픽업 장소">
          {r.pickupPlace}
        </InfoRow>
      </div>
    </div>
  );
}

// ── 핵심 행동 ─────────────────────────────────────
function DetailActions({ r, role, full, deadlinePending, orderBlocked, onOpen, pickupReady, pointsShort, pay }: {
  r: RecruitmentDetail;
  role: Role;
  full: boolean;
  deadlinePending: boolean;
  orderBlocked: boolean;
  onOpen: (k: SheetKind) => void;
  /** 픽업 완료 문구를 정할 구매 시트 조회가 끝났는지 */
  pickupReady: boolean;
  /** 결제 필수 모집의 새 참여에 쓸 기여 포인트가 부족한지(Task 10-1) */
  pointsShort?: boolean;
  /** 결제 필수 모집의 참여자 결제(Task 9). 없으면 기존 행동 그대로다 */
  pay?: { actions: MyPaymentActions; payment: MyPayment | null | undefined; expectedAmount: number | null };
}) {
  const st = r.status;
  if (role === 'GUEST') {
    return st === 'OPEN' ? (
      <ActionBar note="주문은 로그인한 회원만 할 수 있어요.">
        <Button to={deadlinePending ? undefined : `/login?next=${encodeURIComponent(`/r/${r.recruitmentId}`)}`} size="lg" block disabled={deadlinePending}>
          로그인하고 주문하기
        </Button>
      </ActionBar>
    ) : (
      <ActionBar>
        <Button size="lg" block disabled>
          마감된 모집이에요
        </Button>
      </ActionBar>
    );
  }
  if (role === 'MEMBER') {
    if (st !== 'OPEN')
      return (
        <ActionBar>
          <Button size="lg" block disabled>
            마감된 모집이에요
          </Button>
        </ActionBar>
      );
    const blocked = orderBlocked || full || !r.cafe.active || Boolean(pointsShort);
    return (
      <ActionBar note={!r.cafe.active ? '판매가 중단된 카페라 새로 주문할 수 없어요.' : full ? '정원이 다 차서 새로 참여할 수 없어요.'
        : pointsShort ? '사용할 수 있는 기여 포인트가 없어 새로 참여할 수 없어요. 내 정보에서 예약 포인트를 확인해 주세요.' : undefined}>
        <Button size="lg" block icon="plus" disabled={blocked} onClick={() => onOpen('order')}>
          주문 담기
        </Button>
      </ActionBar>
    );
  }
  if (role === 'PARTICIPANT') {
    // 결제 필수 모집: 구매 시작 전 미결제면 결제하기가 주된 행동이다. 마감(CLOSED)도 결제할 수 있다(D2).
    if (pay && (st === 'OPEN' || st === 'CLOSED')) {
      const { actions, payment, expectedAmount } = pay;
      if (actions.canPay) {
        return (
          <ActionBar note={<>구매 시작 전까지 결제하지 않으면 구매 대상에서 제외돼요. <TestPaymentBadge /></>}>
            {st === 'OPEN' && (
              <Button size="lg" variant="secondary" icon="edit" disabled={orderBlocked || Boolean(actions.busy)} onClick={() => onOpen('order')}>
                주문 수정
              </Button>
            )}
            <Button size="lg" block={st !== 'OPEN'} icon="check" disabled={Boolean(actions.busy)} aria-busy={actions.busy === 'pay'} onClick={() => void actions.pay()}>
              {actions.busy === 'pay' ? '결제창을 여는 중…' : expectedAmount !== null ? `${won(expectedAmount)} 결제하기` : '결제하기'}
            </Button>
          </ActionBar>
        );
      }
      if (st === 'OPEN' && payment?.orderLocked) {
        return (
          <ActionBar note="결제한 주문은 바꿀 수 없어요. 바꾸려면 내 결제에서 결제를 취소해 주세요.">
            <Button size="lg" block disabled>
              {paymentStateLabel(payment.state, st, payment.refundFailed).text}
            </Button>
          </ActionBar>
        );
      }
    }
    if (st === 'OPEN')
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" disabled={orderBlocked} onClick={() => onOpen('withdraw')}>
            철회
          </Button>
          <Button size="lg" icon="edit" disabled={orderBlocked} onClick={() => onOpen('order')}>
            내 주문 수정
          </Button>
        </ActionBar>
      );
    if (st === 'CLOSED' || st === 'PURCHASING')
      return (
        <ActionBar note="마감 후에는 주문을 바꿀 수 없어요.">
          <Button size="lg" block disabled>
            구매 결과를 기다리는 중
          </Button>
        </ActionBar>
      );
    return null;
  }
  // HOST
  switch (st) {
    case 'OPEN':
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" onClick={() => onOpen('cancel')}>
            취소
          </Button>
          <Button size="lg" disabled={deadlinePending} onClick={() => onOpen('close')}>
            지금 마감하기
          </Button>
        </ActionBar>
      );
    case 'CLOSED':
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" onClick={() => onOpen('cancel')}>
            취소
          </Button>
          <Button size="lg" onClick={() => onOpen('start')}>
            구매 시작
          </Button>
        </ActionBar>
      );
    case 'PURCHASING':
      return (
        <ActionBar>
          <Button size="lg" block icon="receipt" to={`/r/${r.recruitmentId}/purchase`}>
            구매 관리 열기
          </Button>
        </ActionBar>
      );
    case 'PURCHASE_CONFIRMED':
      return (
        <ActionBar>
          <Button size="lg" variant="secondary" icon="receipt" to={`/r/${r.recruitmentId}/purchase`}>
            구매 결과
          </Button>
          <Button size="lg" icon="check" disabled={!pickupReady} onClick={() => onOpen('pickup')}>
            픽업 완료
          </Button>
        </ActionBar>
      );
    case 'COMPLETED':
      return (
        <ActionBar>
          <Button size="lg" block variant="secondary" icon="receipt" to={`/r/${r.recruitmentId}/purchase`}>
            구매 결과 보기
          </Button>
        </ActionBar>
      );
    case 'CANCELLED':
      // 구매를 시작한 뒤 취소한 모집만 영수증이 있을 수 있다(보관 기간 동안 담당자만 볼 수 있다)
      return r.purchaseStartedAt ? (
        <ActionBar>
          <Button size="lg" block variant="secondary" icon="receipt" to={`/r/${r.recruitmentId}/purchase`}>
            영수증 보기
          </Button>
        </ActionBar>
      ) : null;
    default:
      return null;
  }
}

// ── 역할별 섹션 ───────────────────────────────────
interface SectionProps {
  r: RecruitmentDetail;
  role: Role;
  now: Date;
  deadlinePending: boolean;
  orderBlocked: boolean;
  myOrder: QueryState<MyOrder | null>;
  hostOrders: QueryState<HostOrders>;
  onOpen: (k: SheetKind) => void;
  onUpdated: (next: RecruitmentDetail, message: string) => void;
  onStale: () => void;
  /** 참여자 수령 확인(A7)이 기록됐을 때. 담당자 픽업 실적을 다시 읽는다 */
  onReceived: () => void;
  /** 결제 필수 모집(Task 9)의 결제 조회와 행동. 없으면 결제 화면을 보이지 않는다 */
  payment?: {
    mine: QueryState<MyPayment | null>;
    actions: MyPaymentActions;
    host: QueryState<PaymentStatus>;
    hostSync: HostPaymentSync;
  };
}

function RoleSections({ r, role, now, deadlinePending, orderBlocked, myOrder, hostOrders, onOpen, onUpdated, onStale, onReceived, payment }: SectionProps) {
  const st = r.status;

  if (role === 'GUEST' || role === 'MEMBER') {
    return (
      <>
        {role === 'MEMBER' && Boolean(myOrder.error) && <MyOrderSection query={myOrder} />}
        {st !== 'OPEN' && (
          <Callout tone="muted" icon="lock" title="주문을 더 받지 않는 모집이에요">
            참여자에게만 공지와 구매 결과가 보여요.
          </Callout>
        )}
        <Section title="이렇게 진행돼요">
          <ol className={s.howto}>
            <li>
              <b>마감 전에 주문 담기</b>
              <span>메뉴와 옵션을 고르고 수량을 정해요. 마감 전까지 수정하거나 철회할 수 있어요.</span>
            </li>
            <li>
              <b>담당자가 대신 구매</b>
              <span>마감되면 담당자가 카페에서 모인 주문을 한 번에 사요.</span>
            </li>
            {payment ? (
              <>
                <li>
                  <b>구매 시작 전에 테스트 결제</b>
                  <span>서버가 계산한 주문 금액을 미리 결제해요. 결제하지 않으면 구매 대상에서 제외되고, 결제한 주문은 바꿀 수 없어요.</span>
                </li>
                <li>
                  <b>결과 확인 후 픽업</b>
                  <span>실제로 산 금액이 결제 금액보다 적으면 차액을 환불해요. 음료를 받으면 직접 수령을 확인해요.</span>
                </li>
              </>
            ) : (
              <li>
                <b>결과 확인 후 픽업</b>
                <span>실제로 산 수량과 요청 금액을 확인하고 픽업 장소에서 받아요. 결제는 담당자와 직접 해요.</span>
              </li>
            )}
          </ol>
          {payment && <TestPaymentBadge />}
        </Section>
        {role === 'GUEST' && st === 'OPEN' && (
          <Callout tone="info" icon="user" title="로그인하면 바로 주문할 수 있어요" action={<Button size="sm" variant="secondary" to="/signup">처음이면 가입하기</Button>}>
            이메일과 닉네임만 있으면 돼요.
          </Callout>
        )}
      </>
    );
  }

  if (role === 'PARTICIPANT') {
    return (
      <>
        {st === 'CANCELLED' && <CancelBlock r={r} now={now} />}
        {st === 'COMPLETED' && <CompletedBlock r={r} now={now} />}
        <MyOrderSection query={myOrder} actions={payment && st === 'OPEN' && payment.actions.canPay && (
          <div className={s.orderActions}>
            <Button variant="ghost" disabled={orderBlocked} onClick={() => onOpen('withdraw')}>철회</Button>
          </div>
        )} />
        {payment && <MyPaymentSection r={r} payment={payment.mine} order={myOrder.data} actions={payment.actions} />}
        {payment && <MyPickupSection r={r} payment={payment.mine} onStale={onStale} onReceived={onReceived} />}
        {payment && <ParticipantTradeReport r={r} payment={payment.mine} onStale={onStale} />}
        {(st === 'CLOSED' || st === 'PURCHASING') && (
          <Callout tone="muted" icon="clock" title="구매 결과는 확정 후에 보여요">
            담당자가 구매를 확정하면 실제로 산 수량, 사지 못한 이유, 요청 금액이 여기에 표시돼요.
          </Callout>
        )}
      </>
    );
  }

  // HOST
  return (
    <>
      {st === 'CANCELLED' && <CancelBlock r={r} now={now} />}
      {st === 'COMPLETED' && <CompletedBlock r={r} now={now} />}
      {st === 'PURCHASING' && (
        <Callout tone="warn" icon="receipt" title="구매를 진행하고 있어요">
          구매 관리에서 실제로 산 수량을 기록하고 참여자별 요청 금액을 입력하세요.
        </Callout>
      )}
      {isActive(st) && <NoticeEditor key={r.notice?.updatedAt ?? 'none'} r={r} now={now} onUpdated={onUpdated} onStale={onStale} />}
      <MyOrderSection query={myOrder} actions={st === 'OPEN' && <div className={s.orderActions}>
        {myOrder.data ? <>
          <Button variant="secondary" icon="edit" disabled={orderBlocked} onClick={() => onOpen('order')}>내 주문 수정</Button>
          <Button variant="ghost" disabled={orderBlocked} onClick={() => onOpen('withdraw')}>철회</Button>
        </> : <Button variant="secondary" icon="plus" disabled={orderBlocked || !r.cafe.active || r.remainingQuantity <= 0} onClick={() => onOpen('order')}>내 주문 담기</Button>}
      </div>} />
      <HostOrderSection query={hostOrders} maxQuantity={r.maxQuantity} />
      {payment && <HostPaymentSection r={r} status={payment.host} sync={payment.hostSync}
        settlement={(data) => <HostSettlementSummary data={data} rowAction={(row) => !row.host && (row.settlementAmount ?? 0) > 0 && (
          <TradeReportButton key={row.participationId} recruitmentId={r.recruitmentId} participationId={row.participationId}
            counterpart={row.nickname} reporter="host" onStale={() => { payment.host.reload(); onStale(); }} />
        )} />} />}
      {isActive(st) && (
        <Section title="모집 관리" tone="host">
          <div className={s.manage}>
            {st === 'OPEN' && (
              <>
                <Button variant="ghost" icon="edit" to={deadlinePending ? undefined : `/new?edit=${r.recruitmentId}`} disabled={deadlinePending}>
                  모집 정보 수정
                </Button>
                <p>다른 참여자가 있으면 픽업 장소는 바꿀 수 없고, 마감 시간은 늘리기만 할 수 있어요. 주문이 있으면 카페는 바꿀 수 없어요.</p>
              </>
            )}
            <Button variant="ghost" icon="clock" disabled={deadlinePending} onClick={() => onOpen('return')}>
              예상 복귀 시각 변경
            </Button>
            <p>
              지금은 {whenSeoul(r.expectedReturnAt, now)} 도착 예정이에요. 늦어지는 이유는 공지로 알려 주세요.
            </p>
          </div>
        </Section>
      )}
    </>
  );
}

const NOTICE_MAX = 500;

/** 담당자 공지 등록·수정(종료 전). 교체 방식이며 삭제는 없다 */
function NoticeEditor({ r, now, onUpdated, onStale }: { r: RecruitmentDetail; now: Date; onUpdated: SectionProps['onUpdated']; onStale: () => void }) {
  const [draft, setDraft] = useState(r.notice?.body ?? '');
  const [error, setError] = useState<string | null>(null);
  const [saving, setSaving] = useState(false);
  const inFlight = useRef(false);
  const len = [...draft.trim()].length;

  const save = async () => {
    if (inFlight.current) return;
    if (len === 0) return setError('공지 내용을 입력해 주세요');
    if (len > NOTICE_MAX) return setError(`공지는 ${NOTICE_MAX}자까지 쓸 수 있어요`);
    inFlight.current = true;
    setSaving(true);
    setError(null);
    try {
      onUpdated(await saveNotice(r.recruitmentId, draft), '공지를 저장했어요');
    } catch (err) {
      setError(errorMessage(err));
      if (shouldReload(err)) onStale();
    } finally {
      inFlight.current = false;
      setSaving(false);
    }
  };

  return (
    <Section id={NOTICE_EDITOR_ID} title="담당자 공지" tone="host" aside={r.notice ? <span className={s.stamp}>{whenSeoul(r.notice.updatedAt, now)} 수정</span> : undefined}>
      <div className={s.noticeEdit}>
        <Field
          label="참여자에게 보이는 공지"
          multiline
          rows={3}
          value={draft}
          onChange={(e) => {
            setDraft(e.target.value);
            setError(null);
          }}
          placeholder="복귀 시간 변경이나 픽업 위치를 알려 주세요"
          error={error ?? undefined}
          hint={`참여자만 볼 수 있어요. 한 번에 하나의 공지만 유지돼요. ${len}/${NOTICE_MAX}`}
        />
        <Button size="sm" variant="secondary" onClick={() => void save()} disabled={saving} aria-busy={saving}>
          {saving ? '저장하는 중…' : r.notice ? '공지 수정' : '공지 등록'}
        </Button>
      </div>
    </Section>
  );
}

/** 상태가 바뀌었거나 권한·계정이 달라졌을 수 있는 오류면 최신 상세를 다시 읽는다 */
function shouldReload(err: unknown) {
  if (isAccountChanged(err)) return true;
  return err instanceof ApiError && (err.status === 409 || err.status === 403 || err.status === 404);
}

function CancelBlock({ r, now }: { r: RecruitmentDetail; now: Date }) {
  return (
    <div className={s.terminal} data-tone="cancel">
      <div className={s.terminalHead}>
        <StatusChip status="CANCELLED" />
        {r.cancelledAt && <span className={s.stamp}>{whenSeoul(r.cancelledAt, now)}</span>}
      </div>
      <h2>모집이 취소됐어요</h2>
      {r.cancelReason && (
        <blockquote className={s.quote}>
          <span>담당자가 남긴 취소 사유</span>
          {r.cancelReason}
        </blockquote>
      )}
      <p className={s.muted}>요청 금액은 발생하지 않아요. 같은 카페 모집이 다시 올라오면 게시판에서 참여할 수 있어요.</p>
    </div>
  );
}

function CompletedBlock({ r, now }: { r: RecruitmentDetail; now: Date }) {
  return (
    <div className={s.terminal} data-tone="done">
      <div className={s.terminalHead}>
        <StatusChip status="COMPLETED" />
        {r.completedAt && <span className={s.stamp}>{whenSeoul(r.completedAt, now)}</span>}
      </div>
      <h2>진행을 마쳤어요</h2>
      <p>이 모집의 구매 결과와 요청 금액은 더 이상 바뀌지 않아요.</p>
    </div>
  );
}

// ── 확인 시트 ─────────────────────────────────────
const REASON_MAX = 200;

function ActionSheets({
  kind,
  onClose,
  r,
  now,
  onUpdated,
  onStale,
  onToast,
  hostSheet,
  payment,
}: {
  kind: ManagementSheet;
  onClose: () => void;
  r: RecruitmentDetail;
  now: Date;
  onUpdated: SectionProps['onUpdated'];
  onStale: () => void;
  onToast: (message: string) => void;
  /** 담당자 구매 시트(확정 이후). 픽업 완료 문구에 쓴다 */
  hostSheet: PurchaseSheet | undefined;
  /** 결제 필수 모집의 담당자 결제 현황(A6). 구매 시작·모집 취소 안내와 재동기화에 쓴다 */
  payment?: { status: PaymentStatus | undefined; loading: boolean; sync: HostPaymentSync; reload: () => void };
}) {
  const navigate = useNavigate();
  const [reason, setReason] = useState('');
  const [backHm, setBackHm] = useState(hmSeoul(r.expectedReturnAt));
  const [error, setError] = useState<string | null>(null);
  /** 결제 확인 중·결제 취소 처리 중이라 서버가 막은 경우 "결제 상태 다시 확인"을 함께 보여 준다 */
  const [paymentBlocked, setPaymentBlocked] = useState(false);
  const [busy, setBusy] = useState(false);
  const inFlight = useRef(false);

  const close = () => {
    if (busy) return;
    setError(null);
    onClose();
  };

  /**
   * 변경 요청 공통: 중복 제출을 막고, 실패는 시트 안에 보여 준다(성공으로 표시하지 않음).
   * 응답이 모집 상세가 아닌 요청(픽업 완료)은 성공 뒤 상세를 다시 읽는다.
   */
  const run = async (action: () => Promise<RecruitmentDetail | void>, message: string, after?: () => void) => {
    if (inFlight.current) return;
    inFlight.current = true;
    setBusy(true);
    setError(null);
    setPaymentBlocked(false);
    try {
      const next = await action();
      if (next) onUpdated(next, message);
      else {
        onStale();
        onToast(message);
      }
      setReason('');
      onClose();
      after?.();
    } catch (err) {
      // 결제 관련 409·503은 다음 행동을 알려 주는 문구로 바꾼다. 그 밖의 코드는 서버 메시지 그대로다.
      setError(paymentErrorMessage(err));
      const code = err instanceof ApiError ? err.code : '';
      if (payment && (code === 'PAYMENT_CONFIRMATION_IN_PROGRESS' || code === 'PAYMENT_REFUND_IN_PROGRESS' || code === 'NO_PAID_PARTICIPANTS')) {
        setPaymentBlocked(code !== 'NO_PAID_PARTICIPANTS');
        payment.reload();
      }
      if (shouldReload(err)) onStale();
    } finally {
      inFlight.current = false;
      setBusy(false);
    }
  };

  // 예상 복귀: 모집 중에는 마감 이후, 마감 후에는 현재 이후의 가장 가까운 HH:MM
  const open = r.status === 'OPEN';
  const returnAfter = open ? new Date(r.deadlineAt) : now;
  const returnLimit = addHours(open ? r.deadlineAt : (r.closedAt ?? r.deadlineAt), 24);
  const backAt = isHm(backHm) ? nextOccurrence(backHm, returnAfter) : null;
  const backErr = !backAt
    ? '시각을 입력해 주세요'
    : backAt.getTime() > returnLimit.getTime()
      ? `${whenSeoul(returnLimit, now)}까지만 정할 수 있어요`
      : undefined;
  // 늦어질 때 빠르게 고르는 값(Task 10-4): 지금 예정 시각(이미 지났으면 지금 또는 마감)에서 10·20·30분 뒤. 허용 범위 안의 값만 보인다.
  const quickBase = Math.max(Date.parse(r.expectedReturnAt), returnAfter.getTime());
  const quickTimes = [10, 20, 30]
    .map((minutes) => ({ minutes, hm: hmSeoul(new Date(quickBase + minutes * 60_000)) }))
    .filter(({ hm }) => nextOccurrence(hm, returnAfter).getTime() <= returnLimit.getTime());
  const reasonLen = [...reason.trim()].length;

  const content: Record<Exclude<ManagementSheet, null>, { title: string; body: ReactNode; cta: ReactNode }> = {
    close: {
      title: '지금 마감할까요?',
      body: (
        <p className={s.sheetText}>
          마감하면 모든 참여자의 주문이 그대로 확정되고 다시 열 수 없어요. 현재 {r.orderedQuantity}잔이 모였어요.
        </p>
      ),
      cta: (
        <Button block size="lg" disabled={busy} aria-busy={busy} onClick={() => void run(() => closeRecruitment(r.recruitmentId), '모집을 마감했어요')}>
          {busy ? '마감하는 중…' : '마감하기'}
        </Button>
      ),
    },
    cancel: {
      title: '모집을 취소할까요?',
      body: (
        <div className={s.sheetStack}>
          <p className={s.sheetText}>취소한 모집은 다시 열 수 없어요. 참여자에게 취소 사유가 보여요.</p>
          {payment && (
            <p className={s.sheetText}>
              결제를 마친 참여자에게는 남은 결제 금액 전체를 테스트 환불해요. 결제 승인을 확인 중인 참여자가 있으면 지금은 취소할 수 없어요. <TestPaymentBadge />
            </p>
          )}
          <Field
            label="취소 사유"
            multiline
            rows={3}
            value={reason}
            onChange={(e) => setReason(e.target.value)}
            placeholder="예: 카페가 임시 휴무예요"
            hint={`필수 입력이에요. 참여자에게 그대로 보여요. ${reasonLen}/${REASON_MAX}`}
            error={reasonLen > REASON_MAX ? `취소 사유는 ${REASON_MAX}자까지 쓸 수 있어요` : undefined}
          />
        </div>
      ),
      cta: (
        <Button
          block
          size="lg"
          variant="danger"
          disabled={reasonLen === 0 || reasonLen > REASON_MAX || busy}
          aria-busy={busy}
          onClick={() => void run(() => cancelRecruitment(r.recruitmentId, reason), '모집을 취소했어요')}
        >
          {busy ? '취소하는 중…' : '모집 취소'}
        </Button>
      ),
    },
    return: {
      title: '예상 복귀 시각을 바꿀까요?',
      body: (
        <div className={s.sheetStack}>
          <p className={s.sheetText}>
            {open
              ? '마감 시각 이후, 마감부터 24시간 안으로 정할 수 있어요.'
              : '지금 이후, 마감부터 24시간 안으로 정할 수 있어요. 늦어지는 이유는 공지로 알려 주세요.'}
            {' '}지금은 {whenSeoul(r.expectedReturnAt, now)} 도착 예정이에요.
          </p>
          {quickTimes.length > 0 && (
            <div className={s.quickTimes} role="group" aria-label="빠른 선택">
              {quickTimes.map(({ minutes, hm }) => (
                <Button key={minutes} size="sm" variant={backHm === hm ? 'primary' : 'secondary'} aria-pressed={backHm === hm} onClick={() => setBackHm(hm)}>
                  +{minutes}분 · {hm}
                </Button>
              ))}
            </div>
          )}
          <Field
            label="예상 복귀"
            type="time"
            value={backHm}
            onChange={(e) => setBackHm(e.target.value)}
            error={backErr}
            hint={backAt && !backErr ? `${whenSeoul(backAt, now)} 도착 예정` : undefined}
          />
        </div>
      ),
      cta: (
        <Button
          block
          size="lg"
          disabled={Boolean(backErr) || busy}
          aria-busy={busy}
          onClick={() => backAt && void run(() => changeExpectedReturn(r.recruitmentId, toSeoulIso(backAt)), '예상 복귀 시각을 바꿨어요')}
        >
          {busy ? '저장하는 중…' : '복귀 시각 저장'}
        </Button>
      ),
    },
    start: {
      title: '구매를 시작할까요?',
      body: (
        <div className={s.sheetStack}>
          <p className={s.sheetText}>
            카페에 도착했다면 구매를 시작하세요. 시작한 뒤에는 구매 관리에서 실제로 산 수량과 요청 금액을 기록해요.
          </p>
          {payment && (payment.status
            ? <StartGuide data={payment.status} compact />
            : <p className={s.sheetText} role="status">{payment.loading ? '참여자 결제 현황을 확인하고 있어요.' : '참여자 결제 현황을 불러오지 못했어요. 구매를 시작하면 서버가 결제 상태를 다시 확인해요.'}</p>)}
        </div>
      ),
      cta: (
        <Button block size="lg" disabled={busy} aria-busy={busy}
          onClick={() => void run(() => startPurchase(r.recruitmentId), '구매를 시작했어요', () => navigate(`/r/${r.recruitmentId}/purchase`))}>
          {busy ? '시작하는 중…' : '구매 시작'}
        </Button>
      ),
    },
    pickup: {
      title: hostSheet?.nothingToDeliver ? '진행을 마칠까요?' : '픽업을 완료할까요?',
      body: (
        <p className={s.sheetText}>
          {hostSheet?.nothingToDeliver
            ? '다른 참여자에게 전달할 음료가 없어요. 진행을 마치면 모집이 완료돼요.'
            : '모든 참여자에게 음료를 전달했다면 완료하세요. 완료한 뒤에는 되돌릴 수 없어요.'}
        </p>
      ),
      cta: (
        <Button block size="lg" disabled={busy} aria-busy={busy}
          onClick={() => void run(async () => { await completePickup(r.recruitmentId); },
            hostSheet?.nothingToDeliver ? '진행을 마쳤어요' : '픽업을 완료했어요')}>
          {busy ? '처리하는 중…' : hostSheet?.nothingToDeliver ? '진행 종료' : '픽업 완료'}
        </Button>
      ),
    },
  };
  const c = kind ? content[kind] : undefined;
  return (
    <Sheet
      open={Boolean(c)}
      onClose={close}
      title={c?.title ?? ''}
      footer={
        <>
          {error && (
            <Callout tone="danger" icon="alert" action={paymentBlocked && payment ? (
              <Button size="sm" variant="secondary" disabled={payment.sync.busy} aria-busy={payment.sync.busy}
                onClick={() => void payment.sync.recheck().then(() => { setError(null); setPaymentBlocked(false); })}>
                {payment.sync.busy ? '확인하는 중…' : '결제 상태 다시 확인'}
              </Button>
            ) : undefined}>
              {error}
            </Callout>
          )}
          {c?.cta}
        </>
      }
    >
      {c?.body}
    </Sheet>
  );
}
