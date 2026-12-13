/**
 * 구매 관리 (담당자 · 구매 진행 중 ~ 완료)
 * ① 메뉴별 합산 ② 실제 구매 수량·사유 ③ 참여자별 요청 금액 ④ 확정 → 픽업 완료
 *
 * - 서버 구매 시트(`GET /purchase`)가 기준이다. 상태, 결과, 금액 상태(자동 0원·재확인), 확정 조건(`blockers`)은
 *   서버 응답으로만 표시하고 화면에서 다시 계산하지 않는다(구매 정책 6·7·8장).
 * - 입력은 저장하기 전까지 이 화면의 초안이다. 저장하지 않은 변경이 있으면 일괄 반영·확정을 막고,
 *   확정은 최신 서버 시트를 기준으로 한다.
 * - 회원별 화면이므로 인증 세대가 바뀌면 초안과 조회 결과를 모두 버린다. 담당자 확인(상세의 viewerRole) 전에는
 *   구매 시트를 읽지 않는다. 요청 단위 계정 확인은 공통 API 계층이 모든 구매 API에 적용한다.
 * - 영수증 등록과 AI 분석(F-7)은 선택 단계다(receipt/ReceiptSection). 분석 결과는 구매 수량·금액을 직접 바꾸지 않고,
 *   입력 칸 채우기와 부족분 설명도 기존 구매 수량 저장으로만 기록한다. 확정은 담당자가 수동 또는 AI 활용을 골라 요청한다.
 *   영수증이 없거나 분석이 실패·비활성이어도 수동 확정은 그대로 된다.
 */
import { useEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router';
import { ApiError, errorMessage, isAccountChanged } from '../api/client';
import {
  applyAllPurchased,
  completePickup,
  confirmPurchase,
  fetchPurchaseSheet,
  MAX_REQUESTED_AMOUNT,
  recordPurchaseItems,
  resultMark,
  savePurchaseAmounts,
  shortageReasonError,
  type ConfirmBlocker,
  type PurchaseAmountInput,
  type PurchaseItemInput,
  type PurchaseSheet,
  type PurchaseSheetItem,
  type PurchaseSheetParticipant,
} from '../api/purchase';
import { fetchPaymentStatus } from '../api/payments';
import { cancelRecruitment, fetchRecruitment, parseRecruitmentId } from '../api/recruitments';
import { useHostPaymentSync } from '../payment/HostPayment';
import { TestPaymentBadge } from '../payment/PaymentParts';
import {
  ConfirmRefundPreview,
  ExcludedParticipantsSection,
  exceedsPaid,
  PaidAmountNote,
  PaymentAmountGuide,
  PurchaseRefundPanel,
} from '../payment/PurchasePayment';
import { HostSettlementSummary } from '../payment/Settlement';
import { useApiQuery } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { AuthPending } from '../auth/routes';
import { useToast } from '../components/toast';
import type { RecruitmentStatus } from '../domain/types';
import { ActionBar, MobileHeader } from '../components/AppShell';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { Badge, CupGlyph, ResultMark, StatusChip } from '../components/status';
import { Button, Callout, Field, Section, Segmented, Stepper } from '../components/ui';
import { won } from '../domain/format';
import { RESULT_LABEL, STATUS_LABEL, USAGE_LABEL } from '../domain/labels';
import { ITEM_CLASS_LABEL, classifyItem, optionLabel, type PrefillPlan } from '../receipt/analysisModel';
import { ReceiptSection } from '../receipt/ReceiptSection';
import { useReceipt } from '../receipt/useReceipt';
import { useCaptureStore, type CaptureStore } from '../receipt/ReceiptCapture';
import type { PurchaseResult } from '../domain/types';
import { NotFoundPage } from './NotFoundPage';
import L from './layout.module.css';
import s from './PurchasePage.module.css';

/** 구매 시트를 볼 수 있는 상태(구매 정책 7장) */
const SHEET_STATES: RecruitmentStatus[] = ['PURCHASING', 'PURCHASE_CONFIRMED', 'COMPLETED'];
const CANCEL_REASON_MAX = 200;
const RESULTS: PurchaseResult[] = ['FULL', 'PARTIAL', 'NONE', 'UNCONFIRMED'];

type Ask = null | 'overwrite' | 'confirm' | 'cancel' | 'complete';
type Scope = 'items' | 'amounts' | 'apply' | Exclude<Ask, null | 'overwrite'> | 'overwrite';

export function PurchasePage() {
  const { id: param } = useParams();
  const { generation } = useAuth();
  const id = parseRecruitmentId(param);
  if (id === null) return <NotFoundPage />;
  // 회원이 바뀌면(로그아웃·다른 탭 전환) 이전 담당자의 입력과 조회 결과를 남기지 않는다.
  return <PurchaseView key={`${id}-${generation}`} id={id} />;
}

function PurchaseView({ id }: { id: number }) {
  const capture = useCaptureStore();

  return (
    <>
      {/* 세션 재확인 중 구매 화면이 사라져도 파일 선택 결과를 받는다. */}
      <input ref={capture.input} type="file" accept="image/*" hidden onChange={(e) => void capture.pick(e.target.files?.[0])} />
      <PurchaseContent id={id} capture={capture} />
    </>
  );
}

function PurchaseContent({ id, capture }: { id: number; capture: CaptureStore }) {
  const { session, displaySession, verifySession } = useAuth();
  const { showToast } = useToast();
  const navigate = useNavigate();
  const detail = useApiQuery((signal) => fetchRecruitment(id, signal), [id], { session, refetchOnVisible: true });
  const r = detail.data;
  // 담당자이고 구매 시트를 볼 수 있는 상태로 확인된 뒤에만 읽는다.
  const readable = Boolean(r && r.viewerRole === 'HOST' && SHEET_STATES.includes(r.status));
  const sheetQuery = useApiQuery((signal) => fetchPurchaseSheet(id, signal), [id], {
    session, enabled: readable && !detail.loading, refetchOnVisible: true,
  });
  const sheet = readable ? sheetQuery.data : undefined;
  // 결제 필수 모집(Task 9): 확정 이후 차액 환불·정산 상태는 담당자 결제 현황(A6)으로 본다. 결제가 없는 모집은 읽지 않는다.
  const paymentRequired = r?.paymentRequired === true;
  const paymentStatus = useApiQuery((signal) => fetchPaymentStatus(id, signal), [id, r?.status], {
    session, enabled: readable && paymentRequired && (r?.status === 'PURCHASE_CONFIRMED' || r?.status === 'COMPLETED'), refetchOnVisible: true,
  });
  const paymentSync = useHostPaymentSync({ id, status: paymentStatus, onStale: () => { detail.reload(); sheetQuery.reload(); } });
  // 영수증(F-7): 담당자이고 구매 시트를 볼 수 있을 때만 읽는다. 구매가 끝났다는 응답이면 구매 시트도 다시 읽는다.
  // 상세를 다시 읽는 동안(탭 복귀 등)에도 영수증 상태를 비우지 않는다. 계정이 바뀌면 화면 전체가 새로 만들어진다.
  // 취소된 모집도 담당자는 보관 기간 안의 영수증과 분석 결과를 볼 수만 있다(구매 시트는 없다).
  const cancelledHost = Boolean(r && r.viewerRole === 'HOST' && r.status === 'CANCELLED');
  const receipt = useReceipt({ id, enabled: readable || cancelledHost, onStale: () => refresh(), onConflict: () => sheetQuery.reload() });

  const [qtyDraft, setQtyDraft] = useState<Record<number, number>>({});
  const [reasonDraft, setReasonDraft] = useState<Record<number, string>>({});
  const [amountDraft, setAmountDraft] = useState<Record<number, string>>({});
  const [view, setView] = useState<'menu' | 'member'>('menu');
  const [ask, setAsk] = useState<Ask>(null);
  const [checked, setChecked] = useState(false);
  const [cancelReason, setCancelReason] = useState('');
  const [blockersOpen, setBlockersOpen] = useState(false);
  const [failure, setFailure] = useState<{ scope: Scope; error: unknown } | null>(null);
  const [busy, setBusy] = useState<Scope | null>(null);
  const [confirmPath, setConfirmPath] = useState<'AI' | 'MANUAL'>('MANUAL');
  /** 영수증 수량 채우기로 넣은 저장 전 값과 그 근거(분석). 근거가 바뀌면 손대지 않은 값은 버린다 */
  const [prefillNote, setPrefillNote] = useState<(PrefillPlan & { basis: string; filled: Record<number, number> }) | null>(null);
  const [prefillDropped, setPrefillDropped] = useState(false);
  const inFlight = useRef(false);
  const mounted = useRef(false);
  const checkedDenial = useRef(false);

  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);

  // 담당자가 아니라는 응답(403)이면 권한·계정이 바뀌었을 수 있으므로 세션을 한 번 다시 확인한다.
  useEffect(() => {
    if (!session?.isCurrent()) return;
    if (sheetQuery.data && !sheetQuery.error) checkedDenial.current = false;
    if (!checkedDenial.current && sheetQuery.error instanceof ApiError && sheetQuery.error.status === 403) {
      checkedDenial.current = true;
      verifySession();
    }
  }, [session, sheetQuery.data, sheetQuery.error, verifySession]);

  // 다른 탭·다른 기기에서 상태가 바뀌어 시트와 상세의 상태가 다르면 상세를 다시 읽는다.
  const sheetStatus = sheetQuery.data?.status;
  useEffect(() => {
    if (sheetStatus && r && sheetStatus !== r.status) detail.reload();
    // 상태 값이 바뀔 때만 판단한다.
  }, [sheetStatus, r?.status]);

  const refresh = () => {
    detail.reload();
    sheetQuery.reload();
  };

  /**
   * 변경 요청 공통. 한 번에 하나만 보내고(중복 제출 방지), 실패하면 성공으로 표시하지 않는다.
   * 입력 형식 오류(400)가 아니면 상태·권한·계정이 바뀌었거나 처리 여부를 모를 수 있으므로 최신 시트를 다시 읽는다.
   */
  async function run<T>(scope: Scope, action: () => Promise<T>, done: (result: T) => void, handle?: (error: unknown) => boolean) {
    if (inFlight.current || !session?.isCurrent()) return false;
    inFlight.current = true;
    setBusy(scope);
    setFailure(null);
    try {
      const result = await action();
      if (!mounted.current || !session.isCurrent()) return false;
      done(result);
      return true;
    } catch (error) {
      if (!mounted.current || !session.isCurrent()) return false;
      if (!(error instanceof ApiError && error.status === 400) || isAccountChanged(error)) refresh();
      if (!handle?.(error)) setFailure({ scope, error });
      return false;
    } finally {
      inFlight.current = false;
      setBusy(null);
    }
  }

  const onSheet = (next: PurchaseSheet, message: string) => {
    sheetQuery.setData(next);
    if (next.status !== r?.status) detail.reload();
    showToast(message);
  };

  // ── 초안과 서버 값 ──
  const rows = useMemo(() => sheet?.participants.flatMap((p) => p.items.map((item) => ({ p, item }))) ?? [], [sheet]);
  const qtyOf = (item: PurchaseSheetItem) => qtyDraft[item.orderItemId] ?? item.actualQuantity;
  const reasonOf = (item: PurchaseSheetItem) => reasonDraft[item.orderItemId] ?? item.shortageReason ?? '';
  const isShort = (item: PurchaseSheetItem) => {
    const q = qtyOf(item);
    return q !== null && q < item.quantity;
  };
  const changedItems = rows.filter(({ item }) => {
    const q = qtyOf(item);
    if (q === null) return false;
    if (q !== item.actualQuantity) return true;
    return isShort(item) && reasonOf(item).trim() !== (item.shortageReason ?? '');
  });
  const reasonInvalid = changedItems.some(({ item }) => isShort(item) && Boolean(shortageReasonError(reasonOf(item))));

  const amountEditable = (p: PurchaseSheetParticipant) => !p.host && !p.autoZeroAmount;
  const amountText = (p: PurchaseSheetParticipant) => amountDraft[p.participationId] ?? (p.requestedAmount === null ? '' : String(p.requestedAmount));
  const changedAmounts = (sheet?.participants ?? []).filter((p) => {
    const text = amountText(p);
    return amountEditable(p) && text !== '' && Number(text) !== p.requestedAmount;
  });
  // 결제 필수 모집은 요청 금액 ≤ 결제 금액(D6). 서버도 409 REQUESTED_AMOUNT_EXCEEDS_PAID로 막는다.
  const amountInvalid = changedAmounts.some((p) => Number(amountText(p)) > MAX_REQUESTED_AMOUNT || exceedsPaid(p, amountText(p)));
  const dirty = changedItems.length > 0 || changedAmounts.length > 0;

  // 영수증 교체·재분석·결과 수정으로 채우기 근거가 바뀌면, 그 분석에서 채운 뒤 손대지 않은 저장 전 수량만 버린다.
  // 담당자가 고친 값과 직접 입력한 다른 품목은 그대로 둔다. 근거를 아직 읽는 중이면(undefined) 버리지는 않지만,
  // 채운 근거가 지금도 같다고 확인될 때까지 구매 수량 저장을 막는다.
  const prefillUnconfirmed = prefillNote !== null && receipt.basis !== prefillNote.basis;
  const prefillStale = prefillUnconfirmed && receipt.basis !== undefined;
  useEffect(() => {
    if (!prefillStale || !prefillNote) return;
    const { filled } = prefillNote;
    setQtyDraft((draft) => {
      const next = { ...draft };
      for (const [key, q] of Object.entries(filled)) if (next[Number(key)] === q) delete next[Number(key)];
      return next;
    });
    setPrefillNote(null);
    setPrefillDropped(true);
    showToast('영수증 분석이 바뀌어 영수증으로 채운 저장 전 수량을 지웠어요');
  }, [prefillStale]);

  const saveItems = () => !prefillUnconfirmed && run('items', () => recordPurchaseItems(id, changedItems.map(({ item }) => {
    const q = qtyOf(item) as number;
    return { orderItemId: item.orderItemId, actualQuantity: q, shortageReason: q < item.quantity ? reasonOf(item).trim() || null : null };
  })), (next) => {
    setQtyDraft({});
    setReasonDraft({});
    setPrefillNote(null);
    setPrefillDropped(false);
    onSheet(next, '구매 수량을 저장했어요');
  });

  /** 영수증 검토의 부족분 설명에서 쓰는 구매 수량 저장(같은 API). 저장한 품목의 입력 중인 값은 버린다 */
  const saveReceiptItems = async (inputs: PurchaseItemInput[]) => {
    let saved = null as PurchaseSheet | null;
    await run('items', () => recordPurchaseItems(id, inputs), (next) => {
      saved = next;
      const ids = new Set(inputs.map((i) => i.orderItemId));
      const omit = <V,>(draft: Record<number, V>) => Object.fromEntries(Object.entries(draft).filter(([k]) => !ids.has(Number(k)))) as Record<number, V>;
      setQtyDraft(omit);
      setReasonDraft(omit);
      onSheet(next, '구매 수량을 저장했어요');
    });
    return saved;
  };

  /** 영수증 기준 수량을 입력 칸에 채운다. 저장된 값과 같으면 입력 중인 값을 지운다. 저장은 담당자가 한다 */
  const applyPrefill = (plan: PrefillPlan) => {
    const basis = receipt.basis;
    if (!basis) return;
    // 개수는 상태 갱신 함수 밖에서 센다(갱신 함수는 나중에 실행된다)
    const changes = rows.flatMap(({ item }) => {
      const q = plan.quantities[item.orderItemId];
      return q === undefined ? [] : [{ id: item.orderItemId, q, same: q === item.actualQuantity }];
    });
    const filled = changes.filter((c) => !c.same).length;
    setQtyDraft((draft) => {
      const next = { ...draft };
      for (const { id, q, same } of changes) {
        if (same) delete next[id];
        else next[id] = q;
      }
      return next;
    });
    setPrefillNote({ ...plan, basis, filled: Object.fromEntries(changes.filter((c) => !c.same).map((c) => [c.id, c.q])) });
    setPrefillDropped(false);
    goto('sec-actual');
    const total = Object.keys(plan.quantities).length;
    showToast(total === 0 ? '영수증으로 정할 수 있는 수량이 없어요. 직접 입력해 주세요'
      : filled === 0 ? '저장된 수량이 이미 영수증과 같아요' : `영수증 기준으로 ${filled}개 품목을 채웠어요. 확인하고 저장해 주세요`);
  };

  const saveAmounts = (targets: PurchaseAmountInput[], message: string) =>
    run('amounts', () => savePurchaseAmounts(id, targets), (next) => {
      setAmountDraft((draft) => {
        const rest = { ...draft };
        for (const t of targets) delete rest[t.participationId];
        return rest;
      });
      onSheet(next, message);
    });

  const applyAll = (overwrite: boolean) => run(overwrite ? 'overwrite' : 'apply', () => applyAllPurchased(id, overwrite), (next) => {
    setAsk(null);
    onSheet(next, '주문대로 모두 반영했어요. 다르게 산 품목만 고쳐 주세요.');
  }, (error) => {
    // 일부 구매·미구매 기록이 있으면 덮어쓸지 따로 확인한다(구매 정책 5장).
    if (error instanceof ApiError && error.code === 'PURCHASE_EXCEPTIONS_EXIST') {
      setAsk('overwrite');
      return true;
    }
    return false;
  });

  const aiPayload = receipt.ai.payload;
  const usingAi = confirmPath === 'AI';
  const confirm = () => run('confirm', () => confirmPurchase(id, usingAi && aiPayload ? aiPayload : undefined), (next) => {
    setAsk(null);
    receipt.reloadAll();
    onSheet(next, usingAi
      ? '영수증 분석 결과와 함께 구매를 확정했어요. 참여자에게 구매 결과와 요청 금액이 보여요.'
      : '구매를 확정했어요. 참여자에게 구매 결과와 요청 금액이 보여요.');
  }, (error) => {
    // 영수증이 바뀌었거나 분석 결과가 최신이 아니면 영수증 상태도 다시 읽는다(확정은 되지 않았다).
    // 담당자가 확인한 내용이 더 이상 최신이 아니므로 확인 체크를 풀고 최신 결과를 다시 확인하게 한다.
    if (error instanceof ApiError && error.code.startsWith('RECEIPT_')) {
      receipt.reloadAll();
      setChecked(false);
    }
    return false;
  });

  // 확정 시트를 연 동안 AI 활용 확정의 기준(리비전·분석·비교·편집 버전)이 바뀌면 확인 체크를 다시 받는다
  const aiBasis = aiPayload ? `${aiPayload.receiptRevision}:${aiPayload.analysisId}:${aiPayload.comparisonVersion}:${aiPayload.editVersion}` : null;
  const seenAiBasis = useRef(aiBasis);
  useEffect(() => {
    if (seenAiBasis.current === aiBasis) return;
    seenAiBasis.current = aiBasis;
    if (ask === 'confirm') setChecked(false);
  }, [aiBasis, ask]);

  const complete = () => run('complete', () => completePickup(id), (next) => {
    setAsk(null);
    onSheet(next, next.nothingToDeliver ? '진행을 마쳤어요' : '픽업을 완료했어요');
  });

  const cancel = () => run('cancel', () => cancelRecruitment(id, cancelReason, true), () => {
    showToast('모집을 취소했어요');
    navigate(`/r/${id}`);
  });

  const openAsk = (next: Ask) => {
    if (inFlight.current) return;
    setFailure(null);
    setChecked(false);
    setAsk(next);
  };

  // ── 화면 ──
  // 탭 복귀 확인 중에는 입력 중인 구매 수량·금액을 유지한다. 저장은 확인이 끝날 때까지 공통 API 계층이 막는다.
  if (!displaySession) return <AuthPending title="구매 관리" back={`/r/${id}`} />;
  const header = <MobileHeader back={`/r/${id}`} title="구매 관리" />;
  if (!r) {
    if (detail.error instanceof ApiError && detail.error.code === 'RECRUITMENT_NOT_FOUND') return <NotFoundPage />;
    return <>{header}<Blocked icon={detail.error ? 'alert' : 'clock'} title={detail.error ? '모집을 불러오지 못했어요' : '모집을 불러오고 있어요'}
      text={detail.error ? errorMessage(detail.error) : undefined}
      action={detail.error ? <Button variant="secondary" onClick={detail.reload}>다시 시도</Button> : undefined} /></>;
  }
  if (r.viewerRole !== 'HOST') {
    return <>{header}<Blocked icon="lock" title="구매 담당자만 볼 수 있어요" text="구매 관리는 모집 담당자만 사용해요."
      action={<Button to={`/r/${id}`} variant="secondary">모집 상세로</Button>} /></>;
  }
  if (r.status === 'CANCELLED') {
    return <>{header}
      <div className={L.page}>
        <div className={L.split}>
          <div className={L.splitHead}>
            <header className={s.head}>
              <div className={s.flags}>
                <StatusChip status="CANCELLED" />
                <Link to={`/r/${id}`} className={s.backLink}>모집 상세 보기</Link>
              </div>
              <h1 className={s.title}>영수증 보기</h1>
              <p className={s.sub}>취소된 모집이에요. 보관 기간 동안 등록한 영수증과 분석 결과를 볼 수만 있어요.</p>
            </header>
          </div>
          <div className={L.splitBody}>
            <ReceiptSection state={receipt} capture={capture} sheet={null} saveItems={async () => null} purchaseLocked onPrefill={() => {}} />
          </div>
        </div>
      </div>
    </>;
  }
  if (!SHEET_STATES.includes(r.status)) {
    return <>{header}<Blocked icon="lock" title={`${STATUS_LABEL[r.status]} 상태에서는 구매 관리를 열 수 없어요`}
      text={r.status === 'CLOSED' ? '모집 상세에서 구매를 시작하면 여기서 구매 결과를 기록할 수 있어요.' : '구매 관리는 구매를 시작한 뒤에 사용해요.'}
      action={<Button to={`/r/${id}`} variant="secondary">모집 상세로</Button>} /></>;
  }
  if (!sheet) {
    return <>{header}<Blocked icon={sheetQuery.error ? 'alert' : 'clock'} title={sheetQuery.error ? '구매 시트를 불러오지 못했어요' : '구매 시트를 불러오고 있어요'}
      text={sheetQuery.error ? errorMessage(sheetQuery.error) : undefined}
      action={sheetQuery.error ? <Button variant="secondary" onClick={refresh}>다시 시도</Button> : undefined} /></>;
  }

  const editing = sheet.status === 'PURCHASING';
  const locked = Boolean(busy);
  const items = rows.map(({ item }) => item);
  const counts = items.reduce<Record<PurchaseResult, number>>((acc, item) => ({ ...acc, [resultMark(item.result)]: acc[resultMark(item.result)] + 1 }),
    { UNCONFIRMED: 0, FULL: 0, PARTIAL: 0, NONE: 0 });
  const others = sheet.participants.filter((p) => !p.host);
  const totalAmount = others.reduce((sum, p) => sum + (p.requestedAmount ?? 0), 0);
  const blockers = editing ? sheet.blockers.map((b) => blockerText(b, sheet)) : [];
  if (editing && dirty) blockers.unshift({ id: 'dirty', text: '저장하지 않은 변경이 있어요. 저장하거나 되돌려 주세요', target: changedItems.length ? 'sec-actual' : 'sec-amount' });
  const canConfirm = editing && sheet.blockers.length === 0 && !dirty && !locked && receipt.busy === null;
  const purchased = sheet.totalActualQuantity > 0;
  const errorFor = (scope: Scope | Scope[]) => (failure && ([] as Scope[]).concat(scope).includes(failure.scope) ? failure.error : null);
  const goto = (target: string) => document.getElementById(target)?.scrollIntoView({ behavior: 'smooth', block: 'start' });
  const menus = menuTotals(sheet.participants);
  const reasonLen = [...cancelReason.trim()].length;

  return (
    <>
      {header}
      <div className={L.page}>
        <div className={L.split}>
          <div className={L.splitHead}>
            <header className={s.head}>
              <div className={s.flags}>
                <StatusChip status={sheet.status} />
                <Link to={`/r/${id}`} className={s.backLink}>모집 상세 보기</Link>
              </div>
              <h1 className={s.title}>구매 관리</h1>
              <p className={s.sub}>
                {editing
                  ? `${r.cafe.name}에서 실제로 산 음료를 기록하고 참여자별 요청 금액을 정한 뒤 확정해요.`
                  : sheet.status === 'PURCHASE_CONFIRMED'
                    ? '구매 결과가 확정됐어요. 음료를 전달한 뒤 픽업 완료를 눌러 주세요.'
                    : '진행을 마친 모집이에요. 구매 결과와 요청 금액은 더 이상 바뀌지 않아요.'}
              </p>
            </header>
          </div>

          <div className={L.splitBody}>
            {/* ① 메뉴별 합산 */}
            <Section
              id="sec-sum"
              title={<StepTitle n={1}>주문할 메뉴</StepTitle>}
              aside={<Segmented size="sm" label="합산 보기" value={view} onChange={setView}
                options={[{ value: 'menu', label: '메뉴별' }, { value: 'member', label: '참여자별' }]} />}
              description={paymentRequired && sheet.targetParticipantCount !== undefined
                ? `결제를 마친 구매 대상 ${sheet.targetParticipantCount}명(담당자 포함)의 주문 ${sheet.totalQuantity}잔. 카운터에서 이 목록을 보며 주문하세요.`
                : `마감 시점 사전 주문 ${sheet.totalQuantity}잔. 카운터에서 이 목록을 보며 주문하세요.`}
            >
              {view === 'menu' ? (
                <ul className={s.menuList}>
                  {menus.map((m) => (
                    <li key={m.key}>
                      <span className={s.menuQty}>{m.quantity}</span>
                      <div>
                        <b>{m.menu}</b>
                        <span>{m.option || '옵션 없음'}</span>
                      </div>
                      <em>{m.members.join(', ')}</em>
                    </li>
                  ))}
                </ul>
              ) : (
                <ul className={s.memberList}>
                  {sheet.participants.map((p) => (
                    <li key={p.participationId}>
                      <p>
                        {p.nickname} {p.host && <Badge tone="mine">나</Badge>}
                        <span>{cups(p)}잔</span>
                      </p>
                      {p.items.map((i) => (
                        <div key={i.orderItemId}>
                          {i.menuName} <span>{optionText(i)}</span> <b>×{i.quantity}</b>
                        </div>
                      ))}
                    </li>
                  ))}
                </ul>
              )}
            </Section>

            {/* 영수증 등록·AI 분석(선택, F-7) */}
            <ReceiptSection state={receipt} capture={capture} sheet={sheet} saveItems={saveReceiptItems} purchaseLocked={locked} onPrefill={applyPrefill} />

            {/* ② 실제 구매 수량 */}
            <Section
              id="sec-actual"
              title={<StepTitle n={2}>실제로 산 수량</StepTitle>}
              description={editing ? '요청한 메뉴와 옵션 그대로 산 잔 수만 적어요. 다른 메뉴로 바꿔 산 음료는 반영하지 않아요.' : undefined}
            >
              <div className={s.bulk}>
                {editing && (
                  <Button block variant="ghost" icon="check" disabled={locked || changedItems.length > 0} aria-busy={busy === 'apply'}
                    onClick={() => void applyAll(false)}>
                    주문대로 모두 샀어요
                  </Button>
                )}
                <div className={s.legend} aria-label="구매 결과 범례">
                  {(['UNCONFIRMED', 'FULL', 'PARTIAL', 'NONE'] as PurchaseResult[]).map((res) => (
                    <span key={res}>
                      <CupGlyph result={res} size={14} /> {RESULT_LABEL[res]} <b>{counts[res]}</b>
                    </span>
                  ))}
                </div>
              </div>
              {editing && changedItems.length > 0 && <p className={s.amountNote}>저장하지 않은 수량 변경이 있으면 일괄 반영을 할 수 없어요.</p>}
              {editing && prefillNote && changedItems.length > 0 && (
                <Callout tone="info" icon="receipt" title="영수증 기준으로 채운 값이에요">
                  {prefillUnconfirmed ? '영수증 분석이 그대로인지 확인하는 동안에는 저장할 수 없어요.' : '아직 저장하지 않았어요. 확인한 뒤 구매 수량을 저장해 주세요.'}
                  {prefillNote.skipped.length > 0 && (
                    <> 직접 정해야 하는 메뉴: {prefillNote.skipped.map(({ item, why }) =>
                      `${item.menuName}${optionLabel(item) ? ` (${optionLabel(item)})` : ''} — ${why === 'SPLIT' ? `${ITEM_CLASS_LABEL[classifyItem(item)]}분을 참여자별로 나눠 주세요` : '영수증 수량 확인 불가'}`).join(', ')}</>
                  )}
                </Callout>
              )}
              {editing && prefillDropped && (
                <Callout tone="warn" icon="receipt" title="영수증으로 채운 값을 지웠어요">
                  영수증이 바뀌었거나 분석 결과가 달라져 이전 분석으로 채운 저장 전 수량을 지웠어요. 직접 고친 값은 남겨 뒀어요. 다시 채우거나 직접 입력해 주세요.
                </Callout>
              )}
              {errorFor('apply') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('apply'))}</Callout>}

              <div className={s.actualGroups}>
                {sheet.participants.map((p) => (
                  <div key={p.participationId} className={s.actualGroup}>
                    <p className={s.groupWho}>
                      {p.nickname} {p.host && <Badge tone="mine">나</Badge>}
                    </p>
                    {p.items.map((i) => {
                      const q = qtyOf(i);
                      const res = editing ? draftResult(q, i.quantity) : resultMark(i.result);
                      const short = isShort(i);
                      const reason = reasonOf(i);
                      const reasonError = shortageReasonError(reason);
                      return (
                        <div key={i.orderItemId} className={`${s.itemRow} ${s[`r_${res}`]}`}>
                          <div className={s.itemTop}>
                            <div className={s.itemName}>
                              <b>{i.menuName}</b>
                              <span>{optionText(i)}</span>
                              <span className={s.ordered}>주문 {i.quantity}잔</span>
                            </div>
                            <ResultMark result={res} compact />
                          </div>
                          {editing ? (
                            <>
                              <div className={s.itemCtrl}>
                                <Stepper size="lg" label={`${p.nickname} ${i.menuName} 실제 구매 수량`} value={q} unknown={q === null}
                                  min={0} max={i.quantity}
                                  onChange={(next) => setQtyDraft((d) => ({ ...d, [i.orderItemId]: next }))} />
                                <span className={s.ofText}>/ {i.quantity}잔</span>
                              </div>
                              {short && (
                                <Field
                                  label={q === 0 ? '사지 못한 이유' : `${i.quantity - (q ?? 0)}잔을 사지 못한 이유`}
                                  value={reason}
                                  maxLength={120}
                                  onChange={(e) => setReasonDraft((d) => ({ ...d, [i.orderItemId]: e.target.value }))}
                                  placeholder="예: 품절, 재료 소진"
                                  error={reasonError ?? (!reason.trim() ? '확정 전에 참여자에게 보이는 이유를 적어 주세요' : undefined)}
                                  className={s.reasonField}
                                />
                              )}
                            </>
                          ) : (
                            <p className={s.readQty}>
                              실제 <b>{i.actualQuantity ?? '–'}</b> / {i.quantity}잔
                              {i.shortageReason && <span>사지 못한 이유: {i.shortageReason}</span>}
                            </p>
                          )}
                        </div>
                      );
                    })}
                  </div>
                ))}
              </div>
              {editing && (
                <div className={s.saveRow}>
                  {errorFor('items') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('items'))}</Callout>}
                  <Button variant="ghost" disabled={locked || changedItems.length === 0}
                    onClick={() => { setQtyDraft({}); setReasonDraft({}); setPrefillNote(null); setPrefillDropped(false); }}>
                    되돌리기
                  </Button>
                  <Button disabled={locked || changedItems.length === 0 || reasonInvalid || prefillUnconfirmed} aria-busy={busy === 'items'} onClick={() => void saveItems()}>
                    {busy === 'items' ? '저장하는 중…' : changedItems.length ? `구매 수량 저장 (${changedItems.length})` : '구매 수량 저장'}
                  </Button>
                </div>
              )}
            </Section>

            {/* ③ 참여자별 요청 금액 */}
            <Section
              id="sec-amount"
              title={<StepTitle n={3}>참여자별 요청 금액</StepTitle>}
              description={editing
                ? paymentRequired
                  ? '실제로 산 수량 × 주문 가격으로 자동 계산해요. 할인이나 현장 가격이 다르면 직접 고칠 수 있어요.'
                  : '실제로 산 수량 × 주문 가격으로 자동 계산해요. 할인이나 현장 가격이 다르면 직접 고칠 수 있어요. 송금은 밖에서 직접 주고받아요.'
                : undefined}
            >
              {paymentRequired && editing && <PaymentAmountGuide />}
              <ul className={s.amountList}>
                {sheet.participants.map((p) => {
                  if (p.host)
                    return (
                      <li key={p.participationId} className={s.amountRow}>
                        <div className={s.amountWho}>
                          <b>{p.nickname}</b> <Badge tone="mine">나</Badge>
                          <span>담당자 본인은 요청 금액이 없어요</span>
                        </div>
                      </li>
                    );
                  const text = amountText(p);
                  const recheck = editing && p.amountRecheckRequired && !p.autoZeroAmount;
                  return (
                    <li key={p.participationId} className={`${s.amountRow} ${recheck ? s.amountRecheck : ''}`}>
                      <div className={s.amountWho}>
                        <b>{p.nickname}</b>
                        <span className={s.amountMarks}>
                          {p.items.map((i) => <CupGlyph key={i.orderItemId} result={resultMark(i.result)} size={14} />)}
                          {p.items.reduce((n, i) => n + (i.actualQuantity ?? 0), 0)}/{cups(p)}잔
                        </span>
                      </div>
                      {p.autoZeroAmount ? (
                        <div className={s.autoZero}>
                          <Icon name="lock" size={14} />
                          <span>0원</span>
                          <Badge tone="auto">자동</Badge>
                        </div>
                      ) : editing ? (
                        <div className={s.amountInput}>
                          <input
                            inputMode="numeric"
                            aria-label={`${p.nickname} 요청 금액`}
                            placeholder="금액"
                            value={text === '' ? '' : Number(text).toLocaleString('ko-KR')}
                            onChange={(e) => {
                              const digits = e.target.value.replace(/[^0-9]/g, '').replace(/^0+(?=\d)/, '').slice(0, 7);
                              setAmountDraft((d) => ({ ...d, [p.participationId]: digits }));
                            }}
                          />
                          <span>원</span>
                          {amountDraft[p.participationId] === undefined && (
                            <Badge tone={p.amountManual ? 'edited' : 'auto'}>{p.amountManual ? '직접 수정' : '자동'}</Badge>
                          )}
                        </div>
                      ) : (
                        <b className={s.amountRead}>
                          {p.requestedAmount === null ? '–' : won(p.requestedAmount)}
                          {p.amountManual && <Badge tone="edited">직접 수정</Badge>}
                        </b>
                      )}
                      {editing && !p.autoZeroAmount && (
                        <p className={s.amountNote}>
                          {Number(text) > MAX_REQUESTED_AMOUNT
                            ? `요청 금액은 ${won(MAX_REQUESTED_AMOUNT)}까지 입력할 수 있어요`
                            : exceedsPaid(p, text)
                              ? `결제 금액 ${won(p.paidAmount ?? 0)}을 넘을 수 없어요. 추가 결제는 없어요`
                              : p.requestedAmount === null && amountDraft[p.participationId] === undefined
                                ? `자동 계산 금액 ${won(p.referenceAmount)}이 상한을 넘어 직접 입력해야 해요`
                                : p.amountManual || amountDraft[p.participationId] !== undefined
                                  ? `자동 계산 ${won(p.referenceAmount)} (실제로 산 수량 × 주문 가격)`
                                  : '실제로 산 수량 × 주문 가격으로 계산했어요. 수량을 고치면 함께 바뀌어요'}
                          {p.amountManual && amountDraft[p.participationId] === undefined && (
                            <button type="button" className={s.amountReset} disabled={locked}
                              onClick={() => void saveAmounts([{ participationId: p.participationId, requestedAmount: null }], '자동 계산 금액으로 되돌렸어요')}>
                              자동 계산으로 되돌리기
                            </button>
                          )}
                        </p>
                      )}
                      <PaidAmountNote p={p} text={text} editing={editing} />
                      {p.autoZeroAmount && editing && <p className={s.amountNote}>모든 품목을 사지 못해 0원으로 정해졌어요. 수량을 고치면 자동으로 다시 계산돼요.</p>}
                      {recheck && (
                        <div className={s.recheckRow}>
                          <Badge tone="recheck">재확인 필요</Badge>
                          <span>직접 고친 금액이에요. 구매 수량이 바뀌었으니 금액을 확인해 주세요.</span>
                          {p.requestedAmount !== null && amountDraft[p.participationId] === undefined && (
                            <button type="button" disabled={locked}
                              onClick={() => void saveAmounts([{ participationId: p.participationId, requestedAmount: p.requestedAmount as number }], '요청 금액을 다시 확인했어요')}>
                              이 금액이 맞아요
                            </button>
                          )}
                        </div>
                      )}
                    </li>
                  );
                })}
              </ul>
              {editing && others.some(amountEditable) && (
                <div className={s.saveRow}>
                  {errorFor('amounts') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('amounts'))}</Callout>}
                  <Button variant="ghost" disabled={locked || Object.keys(amountDraft).length === 0} onClick={() => setAmountDraft({})}>
                    되돌리기
                  </Button>
                  <Button disabled={locked || changedAmounts.length === 0 || amountInvalid} aria-busy={busy === 'amounts'}
                    onClick={() => void saveAmounts(changedAmounts.map((p) => ({ participationId: p.participationId, requestedAmount: Number(amountText(p)) })), '요청 금액을 저장했어요')}>
                    {busy === 'amounts' ? '저장하는 중…' : changedAmounts.length ? `요청 금액 저장 (${changedAmounts.length})` : '요청 금액 저장'}
                  </Button>
                </div>
              )}
            </Section>

            {/* 결제 필수 모집: 제외 이력과 확정 이후 차액 환불(Task 9). 결제가 없는 모집에는 보이지 않는다 */}
            <ExcludedParticipantsSection sheet={sheet} />
            {paymentRequired && !editing && (
              <PurchaseRefundPanel sheet={sheet} status={paymentStatus} onRecheck={() => void paymentSync.recheck()}
                rechecking={paymentSync.busy} recheckError={paymentSync.error}>
                {paymentStatus.data && <HostSettlementSummary data={paymentStatus.data} />}
              </PurchaseRefundPanel>
            )}
          </div>

          {/* ④ 확정·픽업 패널 */}
          <aside className={L.splitAside}>
            <section id="sec-confirm" className={s.confirm}>
              <h2 className={s.confirmTitle}>
                <StepTitle n={4}>{editing ? '확정' : sheet.status === 'PURCHASE_CONFIRMED' ? '픽업' : '완료'}</StepTitle>
              </h2>
              <dl className={s.tally}>
                {RESULTS.map((res) => (
                  <div key={res} className={s[`t_${res}`]}>
                    <dt><CupGlyph result={res} size={14} /> {RESULT_LABEL[res]}</dt>
                    <dd>{counts[res]}</dd>
                  </div>
                ))}
              </dl>
              <div className={s.totalRow}>
                <span>{editing ? '저장된 요청 금액 합계' : '요청 금액 합계'}</span>
                <b>{won(totalAmount)}</b>
              </div>

              {editing ? (
                <>
                  <div className={`${s.blockers} ${blockersOpen ? s.blockersOpen : ''}`}>
                    <button type="button" className={s.blockersToggle} onClick={() => setBlockersOpen((v) => !v)} aria-expanded={blockersOpen}>
                      {blockers.length ? <><Icon name="alert" size={16} /> 확정 전에 남은 일 {blockers.length}가지</> : <><Icon name="check" size={16} /> 확정할 준비가 됐어요</>}
                      {blockers.length > 0 && <Icon name="down" size={16} className={s.chev} />}
                    </button>
                    {blockers.length > 0 && (
                      <ul className={s.blockerList}>
                        {blockers.map((b) => (
                          <li key={b.id}>
                            <button type="button" onClick={() => goto(b.target)}>
                              {b.text}
                              <Icon name="chevron" size={14} />
                            </button>
                          </li>
                        ))}
                      </ul>
                    )}
                  </div>
                  <ActionBar note={<button type="button" className={s.barNote} onClick={() => goto('sec-confirm')}>
                    {blockers.length ? `확정 전에 남은 일 ${blockers.length}가지` : '확정할 준비가 됐어요'}
                    <span>합계 {won(totalAmount)}</span>
                  </button>}>
                    <Button size="lg" block disabled={!canConfirm} onClick={() => { setConfirmPath(aiPayload ? 'AI' : 'MANUAL'); openAsk('confirm'); }}>구매 확정</Button>
                  </ActionBar>
                  <div className={s.cancelBox}>
                    <p>산 음료가 하나도 없나요?</p>
                    <Button size="sm" variant="quiet" disabled={locked || purchased} onClick={() => openAsk('cancel')}>모집 취소</Button>
                    {purchased && <span>실제 구매가 기록되어 있어 취소할 수 없어요.</span>}
                  </div>
                </>
              ) : sheet.status === 'PURCHASE_CONFIRMED' ? (
                <>
                  {sheet.analysisUsage && <p className={s.usageNote}><Icon name="receipt" size={14} /> {USAGE_LABEL[sheet.analysisUsage]}</p>}
                  <Callout tone="info" icon={sheet.nothingToDeliver ? 'info' : 'pin'}>
                    {sheet.nothingToDeliver
                      ? '다른 참여자에게 전달할 음료가 없어요. 확인했다면 진행을 마쳐 주세요.'
                      : `${r.pickupPlace}에서 참여자에게 음료를 전달한 뒤 픽업 완료를 눌러 주세요.`}
                  </Callout>
                  <ActionBar>
                    <Button size="lg" block icon="check" disabled={locked} onClick={() => openAsk('complete')}>
                      {sheet.nothingToDeliver ? '진행 종료' : '픽업 완료'}
                    </Button>
                  </ActionBar>
                </>
              ) : (
                <>
                  {sheet.analysisUsage && <p className={s.usageNote}><Icon name="receipt" size={14} /> {USAGE_LABEL[sheet.analysisUsage]}</p>}
                  <Callout tone="success" icon="check">
                    {sheet.nothingToDeliver ? '전달할 음료 없이 진행을 마쳤어요.' : '픽업까지 모두 마쳤어요.'}
                  </Callout>
                </>
              )}
            </section>
          </aside>
        </div>
      </div>

      {/* 일괄 반영 덮어쓰기 확인 */}
      <Sheet open={ask === 'overwrite' && editing} onClose={() => !locked && setAsk(null)} title="예외 결과를 덮어쓸까요?"
        footer={<>
          {errorFor('overwrite') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('overwrite'))}</Callout>}
          <div className={s.sheetBtns}>
            <Button variant="secondary" disabled={locked} onClick={() => setAsk(null)}>그대로 두기</Button>
            <Button disabled={locked} aria-busy={busy === 'overwrite'} onClick={() => void applyAll(true)}>모두 정상 구매로</Button>
          </div>
        </>}>
        <p className={s.sheetText}>
          적게 사거나 사지 못한 품목 {counts.PARTIAL + counts.NONE}개가 있어요. 모두 주문 수량대로 산 것으로 바꾸고, 금액을 입력한 참여자는 다시 확인해야 해요.
        </p>
      </Sheet>

      {/* 구매 확정 */}
      <Sheet open={ask === 'confirm' && editing} onClose={() => !locked && setAsk(null)} title="구매를 확정할까요?"
        subtitle="확정 후에는 구매 결과와 요청 금액을 바꿀 수 없어요."
        footer={<>
          {errorFor('confirm') != null && <Callout tone="danger" icon="alert">{confirmErrorText(errorFor('confirm'))}</Callout>}
          <Button block size="lg" disabled={!checked || !canConfirm || (usingAi && !aiPayload)} aria-busy={busy === 'confirm'} onClick={() => void confirm()}>
            {busy === 'confirm' ? '확정하는 중…' : usingAi ? 'AI 결과와 함께 확정' : '구매 확정'}
          </Button>
        </>}>
        {(receipt.receipt?.image || aiPayload) && (
          <div className={s.paths} role="radiogroup" aria-label="확인 방법">
            <label className={`${s.path} ${usingAi ? s.pathOn : ''} ${!aiPayload ? s.pathOff : ''}`}>
              <input type="radio" name="confirm-path" checked={usingAi} disabled={!aiPayload} onChange={() => setConfirmPath('AI')} />
              <span>
                <b>AI 분석 결과와 함께 확정</b>
                <small>{aiPayload ? '검토를 마친 영수증 분석 결과를 확정 근거로 남겨요' : receipt.ai.reason}</small>
              </span>
            </label>
            <label className={`${s.path} ${!usingAi ? s.pathOn : ''}`}>
              <input type="radio" name="confirm-path" checked={!usingAi} onChange={() => setConfirmPath('MANUAL')} />
              <span>
                <b>직접 확인해 확정</b>
                <small>분석 결과 없이 기록한 수량과 금액으로 확정해요</small>
              </span>
            </label>
          </div>
        )}
        <div className={s.finalSum}>
          <p>정상 {counts.FULL}, 일부 {counts.PARTIAL}, 미구매 {counts.NONE}</p>
          <p>요청 금액 합계 <b>{won(totalAmount)}</b></p>
        </div>
        {paymentRequired && <ConfirmRefundPreview sheet={sheet} />}
        <label className={s.check}>
          <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          <span>실제로 산 음료와 수량, 요청 금액을 직접 확인했어요.</span>
        </label>
        <Callout tone="muted" icon="info">
          미리는 실제 구매나 송금을 검증하지 않아요. 참여자에게는 각자의 구매 결과와 요청 금액, 영수증 분석을 함께 확인했는지만 보여요.
        </Callout>
      </Sheet>

      {/* 구매 진행 중 취소 */}
      <Sheet open={ask === 'cancel' && editing} onClose={() => !locked && setAsk(null)} title="모집을 취소할까요?"
        footer={<>
          {errorFor('cancel') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('cancel'))}</Callout>}
          <Button block size="lg" variant="danger" disabled={!checked || reasonLen === 0 || reasonLen > CANCEL_REASON_MAX || locked || purchased}
            aria-busy={busy === 'cancel'} onClick={() => void cancel()}>
            {busy === 'cancel' ? '취소하는 중…' : '모집 취소'}
          </Button>
        </>}>
        <p className={s.sheetText}>취소한 모집은 다시 열 수 없어요. 참여자에게 취소 사유가 보이고 요청 금액은 발생하지 않아요.</p>
        {paymentRequired && (
          <p className={s.sheetText}>결제한 참여자에게는 남은 결제 금액 전체를 테스트 환불해요. <TestPaymentBadge /></p>
        )}
        <Field label="취소 사유" multiline rows={3} value={cancelReason} onChange={(e) => setCancelReason(e.target.value)}
          placeholder="예: 카페 휴무로 구매하지 못했어요"
          hint={`필수 입력이에요. 참여자에게 그대로 보여요. ${reasonLen}/${CANCEL_REASON_MAX}`}
          error={reasonLen > CANCEL_REASON_MAX ? `취소 사유는 ${CANCEL_REASON_MAX}자까지 쓸 수 있어요` : undefined} />
        <label className={s.check}>
          <input type="checkbox" checked={checked} onChange={(e) => setChecked(e.target.checked)} />
          <span>실제로 산 음료가 하나도 없어요.</span>
        </label>
      </Sheet>

      {/* 픽업 완료·진행 종료 */}
      <Sheet open={ask === 'complete' && sheet.status === 'PURCHASE_CONFIRMED'} onClose={() => !locked && setAsk(null)}
        title={sheet.nothingToDeliver ? '진행을 마칠까요?' : '픽업을 완료할까요?'}
        footer={<>
          {errorFor('complete') != null && <Callout tone="danger" icon="alert">{errorMessage(errorFor('complete'))}</Callout>}
          <Button block size="lg" disabled={locked} aria-busy={busy === 'complete'} onClick={() => void complete()}>
            {busy === 'complete' ? '처리하는 중…' : sheet.nothingToDeliver ? '진행 종료' : '픽업 완료'}
          </Button>
        </>}>
        <p className={s.sheetText}>
          {sheet.nothingToDeliver
            ? '다른 참여자에게 전달할 음료가 없어요. 진행을 마치면 모집이 완료돼요.'
            : '모든 참여자에게 음료를 전달했다면 완료하세요. 완료한 뒤에는 되돌릴 수 없어요.'}
        </p>
      </Sheet>
    </>
  );
}

function Blocked({ icon, title, text, action }: { icon: 'lock' | 'alert' | 'clock'; title: string; text?: string; action?: ReactNode }) {
  return (
    <div className={`${L.page} ${L.narrow}`}>
      <div className={L.empty} role={icon === 'clock' ? 'status' : undefined}>
        <Icon name={icon} size={28} />
        <h2>{title}</h2>
        {text && <p>{text}</p>}
        {action}
      </div>
    </div>
  );
}

/** 저장 전 초안의 결과 표시(서버 규칙과 같은 기준: null 미확인, 0 미구매, 주문 수량과 같으면 정상) */
function draftResult(quantity: number | null, ordered: number): PurchaseResult {
  if (quantity === null) return 'UNCONFIRMED';
  if (quantity === 0) return 'NONE';
  return quantity >= ordered ? 'FULL' : 'PARTIAL';
}

function cups(p: PurchaseSheetParticipant) {
  return p.items.reduce((n, i) => n + i.quantity, 0);
}

function optionText(item: PurchaseSheetItem) {
  return item.options.map((o) => o.optionName).join(', ');
}

/** 메뉴·옵션 조합별 주문 수량(카운터 주문용) */
function menuTotals(participants: PurchaseSheetParticipant[]) {
  const map = new Map<string, { key: string; menu: string; option: string; quantity: number; members: string[] }>();
  for (const p of participants) {
    for (const i of p.items) {
      const key = `${i.menuId}:${i.options.map((o) => o.optionId).sort((a, b) => a - b).join(',')}`;
      const row = map.get(key) ?? { key, menu: i.menuName, option: optionText(i), quantity: 0, members: [] };
      row.quantity += i.quantity;
      if (!row.members.includes(p.nickname)) row.members.push(p.nickname);
      map.set(key, row);
    }
  }
  return [...map.values()];
}

/** 서버의 남은 확정 조건을 화면 문장으로. 개수는 같은 시트에서 센다 */
function blockerText(blocker: ConfirmBlocker, sheet: PurchaseSheet): { id: string; text: string; target: string } {
  const items = sheet.participants.flatMap((p) => p.items);
  const others = sheet.participants.filter((p) => !p.host);
  switch (blocker) {
    case 'ACTUAL_QUANTITY_UNCONFIRMED':
      return { id: blocker, text: `구매 수량을 확인하지 않은 품목 ${items.filter((i) => i.actualQuantity === null).length}개`, target: 'sec-actual' };
    case 'SHORTAGE_REASON_MISSING':
      return { id: blocker, text: `적게 산 이유가 비어 있는 품목 ${items.filter((i) => i.actualQuantity !== null && i.actualQuantity < i.quantity && !i.shortageReason).length}개`, target: 'sec-actual' };
    case 'NOTHING_PURCHASED':
      return { id: blocker, text: '산 음료가 하나도 없어요. 확정 대신 모집을 취소해야 해요', target: 'sec-confirm' };
    case 'REQUESTED_AMOUNT_MISSING':
      return { id: blocker, text: `자동 계산 금액이 ${won(MAX_REQUESTED_AMOUNT)}을 넘어 직접 입력해야 하는 참여자 ${others.filter((p) => !p.autoZeroAmount && p.requestedAmount === null).length}명`, target: 'sec-amount' };
    case 'AMOUNT_RECHECK_REQUIRED':
      return { id: blocker, text: `구매 수량이 바뀌어 직접 고친 금액을 다시 확인할 참여자 ${others.filter((p) => !p.autoZeroAmount && p.amountRecheckRequired).length}명`, target: 'sec-amount' };
  }
}



export function StepTitle({ n, children }: { n: number; children: ReactNode }) {
  return (
    <span className={s.stepTitle}>
      <span className={s.stepNo}>{n}</span>
      {children}
    </span>
  );
}

/** 구매 확정 실패 문구. 영수증 분석 기준이 바뀐 경우 다시 확인하도록 안내한다 */
function confirmErrorText(error: unknown): string {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'RECEIPT_EDIT_CONFLICT':
      case 'RECEIPT_REVISION_CONFLICT':
      case 'RECEIPT_ANALYSIS_NOT_EFFECTIVE':
        return '영수증이나 분석 결과가 바뀌어 최신 결과를 다시 불러왔어요. 바뀐 내용을 확인하고 다시 체크해 주세요.';
      case 'RECEIPT_REVIEW_REQUIRED':
        return '검토하지 않은 분석 항목이 있어요. 분석 결과를 검토하거나 직접 확인해 확정해 주세요.';
      case 'RECEIPT_ANALYSIS_IN_PROGRESS':
        return '영수증을 다시 분석하는 중이에요. 끝난 뒤 확정하거나 직접 확인해 확정해 주세요.';
      case 'RECEIPT_ANALYSIS_EXPIRED':
        return '분석 결과 보관 기간이 지났어요. 직접 확인해 확정해 주세요.';
    }
  }
  return errorMessage(error);
}
