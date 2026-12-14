/**
 * 구매 관리 화면의 영수증 상태(담당자 전용).
 *
 * - 서버가 기준이다. 분석 상태, 유효 결과, 수정 가능 여부(`analysisEditable`), 남은 횟수는 `GET /receipt`로만 판단한다.
 *   그래서 페이지를 떠났다 돌아오거나 새로 열어도 같은 상태가 복원된다.
 * - 분석이 진행 중이면 그 시도의 상세를 2초 간격으로 조회한다. 응답을 받은 뒤 다음 조회를 예약해 요청이 겹치지 않고,
 *   탭이 가려져 있는 동안은 보내지 않는다. 끝나면 영수증 정보를 다시 읽어 유효 결과를 바꾼다.
 * - 분석 요청의 멱등 키는 응답을 받을 때까지 유지한다. 응답이 유실돼 다시 누르면 같은 키로 보내 시도가 두 번 생기지 않고,
 *   성공했거나 서버가 거절하면 버려 다음 분석은 새 키를 쓴다.
 * - 수정·검토는 화면이 본 편집 버전을 보낸다. 다른 탭에서 먼저 바뀌었거나 결과가 더 이상 최신이 아니면(409·410)
 *   최신 상태를 다시 읽고 실패로 알린다.
 */
import { useEffect, useMemo, useRef, useState } from 'react';
import { ApiError, isAbortError, isAccountChanged } from '../api/client';
import {
  ANALYSIS_POLL_MS,
  editAnalysisLines,
  fetchAnalysis,
  fetchReceipt,
  fetchReceiptImage,
  isActiveAnalysis,
  newIdempotencyKey,
  requestAnalysis,
  reviewAnalysis,
  uploadReceipt,
  type AnalysisDetail,
  type AnalysisLine,
  type LineChange,
  type ReviewResolution,
  type ReviewTarget,
} from '../api/receipt';
import type { AiAssistedConfirm } from '../api/purchase';
import { useApiQuery } from '../api/useApiQuery';
import { useAuth } from '../auth/AuthContext';
import { reviewedTargetIds, reviewTally } from './analysisModel';

export type ReceiptScope = 'upload' | 'analyze' | 'lines' | 'review';

/** 분석이 끝난 뒤 영수증 정보를 다시 읽는 최대 횟수(2초부터 두 배씩, 최대 15초 간격). 넘으면 탭 복귀·다시 시도로 읽는다 */
const SETTLE_MAX_TRIES = 6;

/** 브라우저 setTimeout이 받는 최대 지연(부호 있는 32비트 정수). 넘으면 즉시 실행된다 */
export const MAX_TIMEOUT_MS = 2_147_483_647;

/** 다시 읽어야 하는 영수증 오류(다른 탭의 교체·수정, 재분석 시작, 보관 만료, 구매 종료) */
const STALE_CODES = new Set([
  'RECEIPT_REVISION_CONFLICT',
  'RECEIPT_EDIT_CONFLICT',
  'RECEIPT_ANALYSIS_NOT_EFFECTIVE',
  'RECEIPT_ANALYSIS_IN_PROGRESS',
  'RECEIPT_ANALYSIS_EXPIRED',
  'RECEIPT_ANALYSIS_NOT_FOUND',
  'RECEIPT_IMAGE_EXPIRED',
  'RECEIPT_NOT_FOUND',
  'RECEIPT_REVIEW_REQUIRED',
  'PURCHASE_NOT_IN_PROGRESS',
]);

export const isReceiptStale = (error: unknown) => error instanceof ApiError && STALE_CODES.has(error.code);

/** 다른 탭·기기에서 결과가 먼저 바뀌어 화면의 수정·검토 초안이 더 이상 최신이 아닌 오류 */
const CONFLICT_CODES = new Set([
  'RECEIPT_EDIT_CONFLICT',
  'RECEIPT_REVISION_CONFLICT',
  'RECEIPT_ANALYSIS_NOT_EFFECTIVE',
  'RECEIPT_ANALYSIS_IN_PROGRESS',
]);

/** 줄 상태 지문(저장한 연결 방식이 아직 그 줄에 해당하는지 판단) */
function linePrint(l: AnalysisLine): string {
  return JSON.stringify([l.source, l.normalizedMenuName, l.temperature, l.sizeLabel, l.options, l.quantity, l.matchStatus, l.targetKey]);
}

export type Outcome<T> = { ok: true; value: T } | { ok: false; error: unknown };

/** 등록 요청 하나. 같은 사진을 다시 보낼 때는 같은 키와 같은 기준 리비전을 쓴다 */
export interface UploadAttempt {
  blob: Blob;
  key: string;
  expectedRevision: number;
}

export function useReceipt({ id, enabled, onStale, onConflict }: {
  id: number;
  enabled: boolean;
  /** 구매가 끝났다는 응답(구매 시트와 상세를 다시 읽는다) */
  onStale: () => void;
  /** 분석 결과 충돌(구매 시트만 다시 읽는다. 부족분 설명 입력이 최신 실제 수량을 기준으로 하게) */
  onConflict?: () => void;
}) {
  const { session, quietCheck } = useAuth();
  const info = useApiQuery((signal) => fetchReceipt(id, signal), [id], { session, enabled, refetchOnVisible: true });
  /**
   * 교체에 성공한 리비전. 영수증 정보가 이 리비전 이상을 보여 줄 때까지(후속 조회가 실패하거나 늦어도) 이전 리비전의
   * 이미지·분석·편집 가능 여부를 쓰지 않는다. 그동안 영수증 수량 채우기 근거(basis)는 null이라 이전 분석으로 채운
   * 저장 전 수량이 바로 무효가 된다.
   */
  const [replacedRevision, setReplacedRevision] = useState<number | null>(null);
  const serverReceipt = enabled ? info.data : undefined;
  const replacing = Boolean(serverReceipt && replacedRevision !== null && (serverReceipt.image?.revision ?? 0) < replacedRevision);
  const receipt = useMemo(() => (serverReceipt && replacing
    ? { ...serverReceipt, lastRevision: Math.max(serverReceipt.lastRevision, replacedRevision as number), image: null,
      latestAttempt: null, effectiveAnalysisId: null, analysisEditable: false }
    : serverReceipt), [serverReceipt, replacing, replacedRevision]);
  const effectiveId = receipt?.effectiveAnalysisId ?? null;
  const detail = useApiQuery((signal) => fetchAnalysis(id, effectiveId as number, signal), [id, effectiveId], {
    session, enabled: enabled && effectiveId !== null, refetchOnVisible: true,
  });
  // 이전 유효 결과의 응답이 남아 있으면 쓰지 않는다
  const analysis = detail.data && detail.data.analysisId === effectiveId ? detail.data : undefined;
  const setDetail = useRef(detail.setData);
  setDetail.current = detail.setData;

  const latest = receipt?.latestAttempt ?? null;
  const active = latest && isActiveAnalysis(latest.status) ? latest : null;
  const [live, setLive] = useState<AnalysisDetail | null>(null);
  const onStaleRef = useRef(onStale);
  onStaleRef.current = onStale;
  const onConflictRef = useRef(onConflict);
  onConflictRef.current = onConflict;
  /**
   * 수정·검토 충돌 횟수. 검토 화면은 이 값으로 입력 중인 초안(줄 수정, 메모, 부족분 입력)을 버리고 새로 그린다.
   * 충돌한 초안은 최신 버전으로 다시 보내지 않는다. 담당자가 최신 결과를 보고 다시 입력한다.
   */
  const [conflict, setConflict] = useState<{ epoch: number; open: boolean }>({ epoch: 0, open: false });
  /**
   * 충돌 뒤 최신 결과 다시 읽기. null이 아니면 그 읽기가 끝날 때까지 수정·검토를 막는다(실패해도 풀지 않고 다시 읽게 한다).
   * 영수증 정보와 분석 상세를 차례로 읽어 한꺼번에 반영한다. 반영(setData)이 그전에 출발한 조회 응답을 버리므로
   * 늦게 도착한 이전 응답이 최신 결과를 덮지 못한다.
   */
  const [resync, setResync] = useState<{ seq: number; error: unknown } | null>(null);
  const locked = useRef(false);
  locked.current = resync !== null;
  const reloadInfo = useRef(info.reload);
  reloadInfo.current = info.reload;
  const setInfo = useRef(info.setData);
  setInfo.current = info.setData;

  // 진행 중 분석 조회. 시도가 바뀌면(영수증 정보가 끝난 상태를 보여 주면) 멈춘다.
  // 상세가 끝난 상태를 보이면 상세 조회는 그만두고 영수증 정보만 다시 읽는다. 그 조회가 실패해도(일시 오류)
  // 간격을 늘려 정해진 횟수까지 다시 읽어 화면이 진행 중에 멈춰 있지 않게 한다. 요청은 항상 하나씩만 보낸다.
  const activeId = active?.analysisId ?? null;
  useEffect(() => {
    setLive(null);
    if (activeId === null || !session) return;
    const controller = new AbortController();
    let timer: number | undefined;
    let delay = ANALYSIS_POLL_MS;
    /** 끝난 뒤 영수증 정보를 다시 읽은 횟수 */
    let settling = 0;
    const schedule = () => { timer = window.setTimeout(tick, delay); };
    const settle = () => {
      if (settling >= SETTLE_MAX_TRIES) return;
      settling += 1;
      reloadInfo.current();
      delay = Math.min(ANALYSIS_POLL_MS * 2 ** settling, 15_000);
      schedule();
    };
    const tick = async () => {
      // useApiQuery를 거치지 않는 폴링도 마지막 focus 확인 뒤에만 원래 세션으로 보낸다.
      await quietCheck();
      if (controller.signal.aborted || !session.isCurrent()) return;
      if (document.visibilityState !== 'visible') return schedule();
      if (settling > 0) return settle();
      try {
        const next = await fetchAnalysis(id, activeId, controller.signal);
        if (controller.signal.aborted || !session.isCurrent()) return;
        setLive(next);
        delay = ANALYSIS_POLL_MS;
        if (!isActiveAnalysis(next.status)) return settle();
      } catch (error) {
        if (controller.signal.aborted || isAbortError(error) || !session.isCurrent()) return;
        // 일시적인 실패(네트워크·서버 오류)는 간격을 늘려 계속 확인하고, 그 밖의 거절은 영수증 정보를 다시 읽는다.
        if (error instanceof ApiError && error.status >= 400 && error.status < 500) return settle();
        delay = Math.min(delay * 2, 15_000);
      }
      schedule();
    };
    schedule();
    return () => {
      controller.abort();
      window.clearTimeout(timer);
    };
  }, [id, activeId, session, quietCheck]);

  const resyncSeq = resync?.seq ?? null;
  const resyncFailed = resync !== null && resync.error !== null;
  useEffect(() => {
    if (resyncSeq === null || resyncFailed || !session) return;
    const controller = new AbortController();
    const alive = () => !controller.signal.aborted && session.isCurrent();
    (async () => {
      try {
        await quietCheck();
        if (!alive()) return;
        const nextInfo = await fetchReceipt(id, controller.signal);
        // 영수증 정보를 읽는 사이에도 focus 확인이 시작될 수 있다.
        let nextDetail: AnalysisDetail | null = null;
        if (nextInfo.effectiveAnalysisId !== null) {
          await quietCheck();
          if (!alive()) return;
          nextDetail = await fetchAnalysis(id, nextInfo.effectiveAnalysisId, controller.signal);
        }
        if (!alive()) return;
        setInfo.current(nextInfo);
        if (nextDetail) setDetail.current(nextDetail);
        setResync((r) => (r?.seq === resyncSeq ? null : r));
      } catch (error) {
        if (!alive() || isAbortError(error)) return;
        setResync((r) => (r?.seq === resyncSeq ? { ...r, error } : r));
      }
    })();
    return () => controller.abort();
  }, [id, session, quietCheck, resyncSeq, resyncFailed]);

  // 현재 이미지(보관 중일 때만). 조회 결과와 오류 모두 리비전에 묶어 교체 뒤에는 이전 응답을 버린다.
  // 보관 기한(`expiresAt`)이 지나거나 이미지 조회가 만료(410)로 거절되면 그 리비전은 만료로 보고 이미지와 확대 보기를 지운 뒤
  // 영수증 정보를 다시 읽는다(서버 판단으로 갱신).
  const [expiredRevision, setExpiredRevision] = useState<number | null>(null);
  const serverAvailable = receipt?.image?.availability === 'AVAILABLE' ? receipt.image : null;
  const imageRevision = serverAvailable && serverAvailable.revision !== expiredRevision ? serverAvailable.revision : null;
  const expiresAt = imageRevision !== null && serverAvailable ? serverAvailable.expiresAt : null;
  useEffect(() => {
    if (imageRevision === null || !expiresAt) return;
    const deadline = new Date(expiresAt).getTime();
    let timer: number | undefined;
    // 깨어날 때마다 실제 만료 시각을 다시 본다. setTimeout 최대 지연(2,147,483,647ms, 약 24.8일)보다 멀면 그만큼만
    // 기다렸다 남은 시간으로 다시 예약하고, 일찍 깨어나도(타이머 오차·시계 변경) 만료 전이면 다시 예약한다.
    const check = () => {
      const wait = deadline - Date.now();
      if (wait > 0) {
        timer = window.setTimeout(check, Math.min(wait, MAX_TIMEOUT_MS));
        return;
      }
      setExpiredRevision(imageRevision);
      reloadInfo.current();
    };
    check();
    return () => window.clearTimeout(timer);
  }, [imageRevision, expiresAt]);
  const imageQuery = useApiQuery(
    async (signal) => {
      const revision = imageRevision as number;
      try {
        return { revision, blob: await fetchReceiptImage(id, revision, signal), error: null };
      } catch (error) {
        if (isAbortError(error)) throw error;
        return { revision, blob: null, error };
      }
    },
    [id, imageRevision],
    { session, enabled: enabled && imageRevision !== null },
  );
  const imageResult = imageQuery.data?.revision === imageRevision ? imageQuery.data : undefined;
  const imageError = imageResult?.error ?? null;
  useEffect(() => {
    if (imageRevision !== null && imageError instanceof ApiError && (imageError.status === 410 || imageError.code === 'RECEIPT_IMAGE_EXPIRED')) {
      setExpiredRevision(imageRevision);
      reloadInfo.current();
    }
  }, [imageError, imageRevision]);
  const imageBlob = imageResult?.blob ?? null;
  const [preview, setPreview] = useState<{ revision: number; url: string } | null>(null);
  const imageUrl = imageBlob && preview?.revision === imageRevision ? preview.url : null;
  useEffect(() => {
    if (!imageBlob || imageRevision === null) {
      setPreview(null);
      return;
    }
    const url = URL.createObjectURL(imageBlob);
    setPreview({ revision: imageRevision, url });
    return () => URL.revokeObjectURL(url);
  }, [imageBlob, imageRevision]);

  // ── 변경 요청 ──
  const [busy, setBusy] = useState<ReceiptScope | null>(null);
  const [failure, setFailure] = useState<{ scope: ReceiptScope; error: unknown } | null>(null);
  const inFlight = useRef(false);
  const mounted = useRef(false);
  useEffect(() => {
    mounted.current = true;
    return () => { mounted.current = false; };
  }, []);
  const analysisKey = useRef<{ revision: number; key: string } | null>(null);

  const reloadAll = () => {
    info.reload();
    if (effectiveId !== null) detail.reload();
  };

  async function run<T>(scope: ReceiptScope, action: () => Promise<T>): Promise<Outcome<T>> {
    if (inFlight.current || !session?.isCurrent()) return { ok: false, error: null };
    inFlight.current = true;
    setBusy(scope);
    setFailure(null);
    try {
      const value = await action();
      if (mounted.current && (scope === 'lines' || scope === 'review')) setConflict((c) => (c.open ? { ...c, open: false } : c));
      return { ok: true, value };
    } catch (error) {
      if (mounted.current && session.isCurrent()) {
        setFailure({ scope, error });
        const conflicted = (scope === 'lines' || scope === 'review') && error instanceof ApiError && CONFLICT_CODES.has(error.code);
        if (conflicted) {
          // 초안은 바로 버리고(epoch), 최신 결과를 다 읽을 때까지 다시 열거나 보내지 못하게 잠근다
          locked.current = true;
          setConflict((c) => ({ epoch: c.epoch + 1, open: true }));
          setResync((r) => ({ seq: (r?.seq ?? 0) + 1, error: null }));
          onConflictRef.current?.();
        } else if (isReceiptStale(error) || isAccountChanged(error) || !(error instanceof ApiError && error.status === 400)) {
          reloadAll();
        }
        if (error instanceof ApiError && error.code === 'PURCHASE_NOT_IN_PROGRESS') onStaleRef.current();
      }
      return { ok: false, error };
    } finally {
      inFlight.current = false;
      if (mounted.current) setBusy(null);
    }
  }

  const upload = async (attempt: UploadAttempt) => {
    const outcome = await run('upload', () => uploadReceipt(id, attempt.blob, 'receipt.jpg', attempt.expectedRevision, attempt.key));
    if (outcome.ok) {
      // 응답을 받은 즉시 이전 리비전 기준 상태를 버린다. 정보 조회는 그다음이다(실패해도 이전 분석으로 돌아가지 않는다).
      setReplacedRevision((r) => Math.max(r ?? 0, outcome.value.revision));
      info.reload();
    }
    return outcome;
  };

  const analyze = async () => {
    const revision = receipt?.image?.revision;
    if (revision === undefined) return { ok: false, error: null } as Outcome<never>;
    if (analysisKey.current?.revision !== revision) analysisKey.current = { revision, key: newIdempotencyKey() };
    const key = analysisKey.current.key;
    const outcome = await run('analyze', () => requestAnalysis(id, revision, key));
    // 응답을 받았거나(성공) 서버가 판단해 거절했으면 키를 버린다. 처리 여부를 모르는 실패만 같은 키로 다시 보낸다.
    if (outcome.ok || (outcome.error instanceof ApiError && outcome.error.status >= 400 && outcome.error.status < 500)) {
      if (analysisKey.current?.key === key) analysisKey.current = null;
    }
    if (outcome.ok) info.reload();
    return outcome;
  };

  /**
   * 담당자가 이 화면에서 저장한 줄의 연결 방식. 서버 응답은 결과(MATCHED·UNRESOLVED·EXCLUDED)만 담고 방식(AUTO·SELECT 등)은
   * 담지 않아, 저장 직후 줄 상태의 지문과 함께 기억한다. 줄이 그 뒤 다른 곳에서 바뀌어 지문이 다르면 쓰지 않는다.
   * 계정이 바뀌면 화면과 함께 버려진다.
   */
  const savedModes = useRef(new Map<string, { mode: LineChange['match']['mode']; print: string }>());
  const rememberModes = (analysisId: number, lines: LineChange[], next: AnalysisDetail) => {
    const after = new Map((next.result?.current.lines ?? []).map((l) => [l.lineNo, l]));
    for (const change of lines) {
      const line = after.get(change.lineNo);
      if (line) savedModes.current.set(`${analysisId}:${change.lineNo}`, { mode: change.match.mode, print: linePrint(line) });
    }
  };
  /** 이 화면에서 저장한 연결 방식(지금 줄 상태가 저장 직후와 같을 때만) */
  const savedMode = (line: AnalysisLine): LineChange['match']['mode'] | null => {
    if (!analysis) return null;
    const saved = savedModes.current.get(`${analysis.analysisId}:${line.lineNo}`);
    return saved && saved.print === linePrint(line) ? saved.mode : null;
  };

  /** 수정·검토 후 해제된 검토 수와 함께 결과를 반영한다 */
  const applyEdit = (before: AnalysisDetail, next: AnalysisDetail) => {
    detail.setData(next);
    const prev = before.result ? reviewedTargetIds(before.result.current) : new Set<string>();
    const after = next.result ? reviewedTargetIds(next.result.current) : new Set<string>();
    let released = 0;
    for (const target of prev) if (!after.has(target)) released += 1;
    return released;
  };

  const editLines = async (lines: LineChange[]) => {
    const base = analysis;
    if (!base?.result || locked.current) return { ok: false, error: null } as Outcome<never>;
    const version = { receiptRevision: base.receiptRevision, expectedEditVersion: base.result.editVersion };
    const outcome = await run('lines', () => editAnalysisLines(id, base.analysisId, version, lines));
    if (!outcome.ok) return outcome;
    rememberModes(base.analysisId, lines, outcome.value);
    return { ok: true, value: { detail: outcome.value, released: applyEdit(base, outcome.value) } } as const;
  };

  const review = async (targets: ReviewTarget[], resolution: ReviewResolution) => {
    const base = analysis;
    if (!base?.result || locked.current) return { ok: false, error: null } as Outcome<never>;
    const version = { receiptRevision: base.receiptRevision, expectedEditVersion: base.result.editVersion };
    const outcome = await run('review', () => reviewAnalysis(id, base.analysisId, version, targets, resolution));
    if (outcome.ok) detail.setData(outcome.value);
    return outcome;
  };

  /** AI 활용 확정에 보낼 값과, 지금 고를 수 없으면 그 이유 */
  const ai = useMemo((): { payload: AiAssistedConfirm | null; reason: string | null; remaining: number } => {
    if (!receipt?.image) return { payload: null, reason: '등록한 영수증이 없습니다', remaining: 0 };
    if (active) return { payload: null, reason: '영수증 분석이 진행 중입니다', remaining: 0 };
    if (!receipt.effectiveAnalysisId) return { payload: null, reason: '사용할 수 있는 분석 결과가 없습니다', remaining: 0 };
    if (!analysis?.result || !analysis.effective) return { payload: null, reason: '분석 결과를 불러오는 중', remaining: 0 };
    if (!receipt.analysisEditable) return { payload: null, reason: '지금은 분석 결과를 쓸 수 없습니다', remaining: 0 };
    const { remaining } = reviewTally(analysis.result.current);
    if (remaining > 0) return { payload: null, reason: `검토할 항목 ${remaining}개가 남았습니다`, remaining };
    return {
      payload: {
        receiptRevision: analysis.receiptRevision,
        analysisId: analysis.analysisId,
        comparisonVersion: analysis.result.comparisonVersion,
        editVersion: analysis.result.editVersion,
      },
      reason: null,
      remaining: 0,
    };
  }, [receipt, active, analysis]);

  /**
   * 영수증 수량 채우기의 근거. 이미지 리비전, 유효 분석, 비교 항목별 영수증 수량이 같으면 같은 값이다.
   * 아직 읽는 중이면 undefined(판단 보류), 쓸 수 있는 분석이 없으면 null이다.
   */
  const basis = useMemo((): string | null | undefined => {
    if (!receipt) return undefined;
    if (replacing) return null;
    if (!receipt.image || receipt.effectiveAnalysisId === null) return null;
    if (!analysis?.result) return detail.error ? null : undefined;
    const items = analysis.result.current.comparisonItems
      .map((i) => `${i.targetKey}:${i.result}:${i.receiptQuantity ?? '-'}:${i.knownQuantity}`).join(',');
    return `${receipt.image.revision}|${analysis.analysisId}|${items}`;
  }, [receipt, analysis, detail.error, replacing]);

  const errorFor = (scope: ReceiptScope) => (failure?.scope === scope ? failure.error : null);
  const clearFailure = () => setFailure(null);
  const dismissConflict = () => setConflict((c) => ({ ...c, open: false }));
  const retryResync = () => setResync((r) => (r ? { seq: r.seq + 1, error: null } : r));

  return {
    receipt,
    loading: info.loading,
    error: info.error,
    analysis,
    analysisError: detail.error,
    analysisLoading: detail.loading,
    active,
    live,
    imageUrl,
    /** 이미지를 볼 수 있는지(서버가 보관 중이라 하고, 화면 기준으로도 기한이 지나지 않았는지) */
    imageAvailable: imageRevision !== null,
    imageError,
    busy,
    errorFor,
    clearFailure,
    reloadAll,
    upload,
    analyze,
    editLines,
    review,
    ai,
    basis,
    conflict,
    dismissConflict,
    /** 충돌 뒤 최신 결과를 읽는 중이거나 그 읽기가 실패해 수정·검토를 막고 있는지 */
    resyncing: resync !== null,
    resyncError: resync?.error ?? null,
    retryResync,
    /** 교체는 끝났고 새 리비전의 영수증 정보를 아직 읽지 못한 동안 */
    replacing,
    savedMode,
  };
}

export type ReceiptState = ReturnType<typeof useReceipt>;
