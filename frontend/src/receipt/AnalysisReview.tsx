/**
 * 영수증 분석 결과 검토(담당자). 사전 주문과 영수증의 비교 항목, 영수증에서 읽은 줄을 보여 주고
 * 줄 수정(재비교)·검토(메모·공통 설명·부족분 설명)를 서버 계약대로 보낸다.
 *
 * - 판정과 검토 유지·해제는 서버 응답이 기준이다. 화면은 응답을 그대로 그린다.
 * - 부족분 설명은 기존 구매 수량 저장(`PATCH /purchase/items`)으로 실제 수량·사유를 기록한 뒤 보낸다.
 *   누구 몫을 덜 샀는지는 담당자가 정한다(영수증으로는 알 수 없다).
 * - 구매 진행 중이 아니거나 분석이 수정 불가 상태(재분석 중 등)면 읽기 전용이다.
 */
import { useMemo, useState } from 'react';
import { ApiError, errorMessage } from '../api/client';
import {
  REVIEW_NOTE_MAX,
  type AnalysisLine,
  type AnalysisSnapshot,
  type ComparisonItem,
  type LineChange,
  type LineMatch,
  type ReviewResolution,
  type ReviewTarget,
  type StoredReview,
  type Temperature,
} from '../api/receipt';
import { shortageReasonError, type PurchaseItemInput, type PurchaseSheet } from '../api/purchase';
import { Icon } from '../components/Icon';
import { Sheet } from '../components/Sheet';
import { useToast } from '../components/toast';
import { Badge } from '../components/status';
import { Button, Callout, Field, Segmented, Stepper } from '../components/ui';
import {
  checkShortage,
  classifyItem,
  comboRows,
  counts,
  groupEligibleItem,
  ISSUE_LABEL,
  ITEM_CLASS_LABEL,
  itemNeedsReview,
  LINE_LIMITS,
  lineNeedsReview,
  lineTitle,
  optionLabel,
  reviewTally,
  shortageEligible,
  shortageOf,
  type ComboRow,
} from './analysisModel';
import type { Outcome, ReceiptState } from './useReceipt';
import s from './Receipt.module.css';

interface Props {
  open: boolean;
  onClose: () => void;
  state: ReceiptState;
  /** 구매 시트. 취소된 모집은 시트가 없어(null) 읽기 전용이다 */
  sheet: PurchaseSheet | null;
  /** 구매 진행 중이고 분석 결과를 고칠 수 있는지 */
  canEdit: boolean;
  /** 기존 구매 수량 저장. 성공하면 최신 시트 */
  saveItems: (inputs: PurchaseItemInput[]) => Promise<PurchaseSheet | null>;
  purchaseLocked: boolean;
}

/** 영수증 변경 요청 실패를 화면 문장으로. 다시 읽은 경우를 알려 준다 */
export function receiptErrorText(error: unknown): string {
  if (!(error instanceof ApiError)) return errorMessage(error);
  switch (error.code) {
    case 'RECEIPT_EDIT_CONFLICT':
      return '다른 곳에서 결과가 먼저 바뀌어 최신 결과를 다시 불러왔어요. 확인하고 다시 시도해 주세요.';
    case 'RECEIPT_ANALYSIS_IN_PROGRESS':
      return '영수증을 다시 분석하는 중이라 지금은 고칠 수 없어요. 분석이 끝난 뒤 다시 시도해 주세요.';
    case 'RECEIPT_ANALYSIS_NOT_EFFECTIVE':
      return '더 새로운 분석 결과가 있어 다시 불러왔어요. 새 결과로 다시 확인해 주세요.';
    case 'RECEIPT_REVISION_CONFLICT':
      return '영수증이 바뀌어 다시 불러왔어요. 새 영수증으로 다시 확인해 주세요.';
    case 'RECEIPT_ANALYSIS_EXPIRED':
      return '분석 결과 보관 기간이 지났어요. 직접 확인해 확정해 주세요.';
    default:
      return errorMessage(error);
  }
}

export function AnalysisReview({ open, onClose, state, sheet, canEdit, saveItems, purchaseLocked }: Props) {
  const { analysis } = state;
  const current = analysis?.result?.current;
  const [showImage, setShowImage] = useState(false);
  const [showMatched, setShowMatched] = useState(false);
  const [showLines, setShowLines] = useState(false);
  const busy = state.busy !== null || purchaseLocked;

  const nicknames = useMemo(() => {
    const map = new Map<number, string>();
    for (const p of sheet?.participants ?? []) for (const i of p.items) map.set(i.orderItemId, p.nickname);
    return map;
  }, [sheet]);

  return (
    <Sheet open={open} onClose={onClose} variant="modal" wide title="영수증 분석 결과"
      subtitle="AI 결과는 참고용이에요. 실제 구매 수량과 요청 금액은 직접 저장한 값으로 정해져요.">
      {!current ? (
        <Callout tone={state.analysisError ? 'danger' : 'muted'} icon={state.analysisError ? 'alert' : 'clock'}>
          {state.analysisError ? receiptErrorText(state.analysisError) : '분석 결과를 불러오고 있어요.'}
        </Callout>
      ) : (
        // 충돌하면 입력 중이던 초안을 모두 버리고 최신 결과로 새로 그린다(key)
        <div className={s.review} key={state.conflict.epoch}>
          {(state.conflict.open || state.resyncing) && (
            <Callout tone="warn" icon="alert" title="다른 곳에서 결과가 먼저 바뀌었어요">
              {state.resyncError != null ? (
                <>최신 결과를 불러오지 못했어요. 입력 중이던 내용은 보내지 않고 지웠어요. 최신 결과를 불러온 뒤에 고칠 수 있어요.{' '}
                  <Button size="sm" variant="ghost" onClick={state.retryResync}>다시 불러오기</Button></>
              ) : state.resyncing
                ? '입력 중이던 내용은 보내지 않고 지웠어요. 최신 결과를 불러오는 동안에는 고칠 수 없어요.'
                : '최신 결과를 다시 불러왔어요. 입력 중이던 내용은 보내지 않고 지웠어요. 바뀐 내용을 확인한 뒤 다시 입력해 주세요.'}
            </Callout>
          )}
          <Summary snapshot={current} />
          {analysis?.result?.coverage === 'PARTIAL' && (
            <Callout tone="warn" icon="alert">영수증 일부만 읽었어요. 읽지 못한 부분도 확인하고 설명해 주세요.</Callout>
          )}
          {!canEdit && !state.resyncing && (
            <Callout tone="muted" icon="lock">
              {!sheet ? '취소된 모집이라 분석 결과는 볼 수만 있어요.'
                : sheet.status === 'PURCHASING' ? '지금은 분석 결과를 고칠 수 없어요(다시 분석하는 중이거나 새 결과가 필요해요).' : '구매가 끝나 분석 결과는 볼 수만 있어요.'}
            </Callout>
          )}

          {state.imageUrl && (
            <div>
              <button type="button" className={`${s.fold} ${showImage ? s.foldOpen : ''}`} aria-expanded={showImage} onClick={() => setShowImage((v) => !v)}>
                영수증 이미지 {showImage ? '접기' : '보기'} <Icon name="down" size={16} />
              </button>
              {showImage && <img className={s.reviewImg} src={state.imageUrl} alt="등록한 영수증" />}
            </div>
          )}

          {canEdit && <GroupNoteCard snapshot={current} state={state} busy={busy} />}

          <NeedsReview snapshot={current} state={state} sheet={sheet} canEdit={canEdit} busy={busy}
            nicknames={nicknames} saveItems={saveItems} />

          <div>
            <button type="button" className={`${s.fold} ${showMatched ? s.foldOpen : ''}`} aria-expanded={showMatched} onClick={() => setShowMatched((v) => !v)}>
              일치한 항목 {current.comparisonItems.filter((i) => i.result === 'MATCH').length}개 {showMatched ? '접기' : '보기'}
              <Icon name="down" size={16} />
            </button>
            {showMatched && (
              <div className={s.cards}>
                {current.comparisonItems.filter((i) => i.result === 'MATCH').map((item) => (
                  <ItemCard key={item.targetKey} item={item} snapshot={current} state={state} sheet={sheet}
                    canEdit={false} busy={busy} nicknames={nicknames} saveItems={saveItems} />
                ))}
              </div>
            )}
          </div>

          <div>
            <button type="button" className={`${s.fold} ${showLines ? s.foldOpen : ''}`} aria-expanded={showLines} onClick={() => setShowLines((v) => !v)}>
              영수증에서 읽은 줄 {current.lines.length}개 {showLines ? '접기' : '보기'}
              <Icon name="down" size={16} />
            </button>
            {showLines && (
              <div className={s.cards}>
                {current.lines.map((line) => (
                  <LineCard key={line.lineNo} line={line} snapshot={current} state={state} canEdit={canEdit} busy={busy} withReview={false} />
                ))}
              </div>
            )}
          </div>
        </div>
      )}
    </Sheet>
  );
}

/** 분류별 개수와 검토 진행 */
export function Summary({ snapshot }: { snapshot: AnalysisSnapshot }) {
  const c = counts(snapshot);
  const tally = reviewTally(snapshot);
  const cells: { key: string; label: string; n: number }[] = [
    { key: 'MATCH', label: '일치', n: c.MATCH },
    { key: 'SHORTAGE', label: '부족', n: c.SHORTAGE },
    { key: 'EXCESS', label: '초과', n: c.EXCESS + c.EXTRA },
    { key: 'UNKNOWN', label: '확인 불가', n: c.UNKNOWN },
    { key: 'LINES', label: '미식별 줄', n: c.unresolvedLines },
  ];
  return (
    <>
      <div className={s.counts}>
        {cells.map((cell) => (
          <div key={cell.key} className={`${s[`k_${cell.key}`]} ${cell.n === 0 ? s.zero : ''}`}>
            <b>{cell.n}</b>
            {cell.label}
          </div>
        ))}
      </div>
      <p className={`${s.tally} ${tally.remaining ? s.tallyLeft : s.tallyDone}`}>
        <Icon name={tally.remaining ? 'alert' : 'check'} size={16} />
        {tally.total === 0
          ? '검토할 항목이 없어요'
          : tally.remaining
            ? `검토할 항목 ${tally.remaining}개가 남았어요 (${tally.reviewed}/${tally.total})`
            : `검토할 항목 ${tally.total}개를 모두 확인했어요`}
      </p>
    </>
  );
}

interface CardProps {
  snapshot: AnalysisSnapshot;
  state: ReceiptState;
  canEdit: boolean;
  busy: boolean;
}

function NeedsReview({ snapshot, state, sheet, canEdit, busy, nicknames, saveItems }: CardProps & {
  sheet: PurchaseSheet | null;
  nicknames: Map<number, string>;
  saveItems: Props['saveItems'];
}) {
  const items = snapshot.comparisonItems.filter(itemNeedsReview);
  const lines = snapshot.lines.filter(lineNeedsReview);
  // 아직 검토하지 않은 대상을 먼저
  const sortedItems = [...items].sort((a, b) => Number(a.review !== null) - Number(b.review !== null));
  const sortedLines = [...lines].sort((a, b) => Number(a.review !== null) - Number(b.review !== null));
  if (items.length + lines.length === 0) {
    return <Callout tone="success" icon="check">사전 주문과 영수증이 모두 일치해요.</Callout>;
  }
  return (
    <div className={s.cards}>
      <p className={s.groupTitle}>확인이 필요한 항목</p>
      {sortedItems.map((item) => (
        <ItemCard key={item.targetKey} item={item} snapshot={snapshot} state={state} sheet={sheet}
          canEdit={canEdit} busy={busy} nicknames={nicknames} saveItems={saveItems} />
      ))}
      {sortedLines.map((line) => (
        <LineCard key={line.lineNo} line={line} snapshot={snapshot} state={state} canEdit={canEdit} busy={busy} withReview />
      ))}
    </div>
  );
}

function ItemCard({ item, snapshot, state, sheet, canEdit, busy, nicknames, saveItems }: CardProps & {
  item: ComparisonItem;
  sheet: PurchaseSheet | null;
  nicknames: Map<number, string>;
  saveItems: Props['saveItems'];
}) {
  const kind = classifyItem(item);
  const needs = itemNeedsReview(item);
  const target: ReviewTarget = { type: 'COMPARISON', targetKey: item.targetKey };
  const related = snapshot.lines.filter((l) => l.targetKey === item.targetKey
    || (l.matchStatus === 'UNRESOLVED' && (l.candidateScope === 'ALL' || l.candidateKeys.includes(item.targetKey))));
  const receiptText = item.receiptQuantity !== null
    ? `${item.receiptQuantity}잔`
    : item.knownQuantity > 0 ? `확인 불가 (최소 ${item.knownQuantity}잔)` : '확인 불가';

  return (
    <div className={`${s.card} ${!needs ? s.cardPlain : item.review ? s.cardDone : s.cardNeed}`}>
      <div className={s.cardHead}>
        <span className={`${s.cls} ${s[`c_${kind}`]}`}>{ITEM_CLASS_LABEL[kind]}</span>
        {needs && (
          <span className={s.cardState}>
            {item.review ? <><Icon name="check" size={14} /> 검토함</> : '검토 필요'}
          </span>
        )}
      </div>
      <div className={s.itemName}>
        <b>{item.menuName}</b>
        <span>{optionLabel(item) || '옵션 없음'}</span>
      </div>
      <div className={s.qtyRow}>
        <span>주문 <b>{item.kind === 'EXTRA' ? '없음' : `${item.orderedQuantity}잔`}</b></span>
        <span>영수증 <b>{receiptText}</b></span>
        {kind === 'SHORTAGE' && <span>부족 <b>{shortageOf(item)}잔</b></span>}
      </div>
      {related.length > 0 && (
        <div className={s.related}>
          {related.map((l) => (
            <span key={l.lineNo}>{l.targetKey === item.targetKey ? '영수증 줄' : '관련될 수 있는 줄'}: {l.rawText ?? lineTitle(l)}</span>
          ))}
        </div>
      )}
      {needs && item.review && (
        <ReviewedBox review={item.review} nicknames={nicknames} canEdit={canEdit} busy={busy}
          onClear={() => state.review([target], null)} />
      )}
      {needs && !item.review && canEdit && sheet && (
        <ItemReviewForm key={`${item.result}-${shortageEligible(item)}`} item={item} target={target} sheet={sheet} state={state} busy={busy} saveItems={saveItems} />
      )}
    </div>
  );
}

function ItemReviewForm({ item, target, sheet, state, busy, saveItems }: {
  item: ComparisonItem;
  target: ReviewTarget;
  sheet: PurchaseSheet;
  state: ReceiptState;
  busy: boolean;
  saveItems: Props['saveItems'];
}) {
  const shortage = shortageEligible(item);
  const [mode, setMode] = useState<'shortage' | 'note'>(shortage ? 'shortage' : 'note');
  return (
    <div className={s.form}>
      {shortage && (
        <Segmented size="sm" label="설명 방법" value={mode} onChange={setMode}
          options={[{ value: 'shortage', label: '구매 수량으로 설명' }, { value: 'note', label: '메모로 설명' }]} />
      )}
      {mode === 'shortage' && shortage ? (
        <ShortagePanel item={item} target={target} rows={comboRows(sheet, item)} state={state} busy={busy} saveItems={saveItems} />
      ) : (
        <NoteForm busy={busy} placeholder={placeholderFor(item)} onSubmit={(note) => state.review([target], { type: 'NOTE', note })} />
      )}
    </div>
  );
}

function placeholderFor(item: ComparisonItem) {
  switch (classifyItem(item)) {
    case 'SHORTAGE':
      return '예: 품절로 1잔을 사지 못했어요';
    case 'EXCESS':
    case 'EXTRA':
      return '예: 담당자가 따로 산 음료예요';
    default:
      return '예: 영수증 인쇄가 흐려 수량이 보이지 않아요';
  }
}

/**
 * 부족분을 같은 조합 주문 품목의 실제 구매 수량·사유로 설명한다. 입력한 값을 기존 구매 수량 저장으로 기록하고
 * 덜 산 품목으로 부족분 설명을 보낸다. 서버와 같은 기준으로 미리 확인한다.
 */
function ShortagePanel({ item, target, rows, state, busy, saveItems }: {
  item: ComparisonItem;
  target: ReviewTarget;
  rows: ComboRow[];
  state: ReceiptState;
  busy: boolean;
  saveItems: Props['saveItems'];
}) {
  const { showToast } = useToast();
  // 담당자가 손댄 품목만 기억하고, 나머지는 항상 최신 구매 시트 값을 쓴다(다른 탭에서 저장한 값을 덮지 않게)
  const [edits, setEdits] = useState<Record<number, { quantity: number | null; reason: string }>>({});
  const values: Record<number, { quantity: number | null; reason: string }> = Object.fromEntries(rows.map(({ item: i }) =>
    [i.orderItemId, edits[i.orderItemId] ?? { quantity: i.actualQuantity, reason: i.shortageReason ?? '' }]));
  const setValues = setEdits;
  const [error, setError] = useState<string | null>(null);
  const check = checkShortage(rows, item, values);
  const changed = rows.filter(({ item: i }) => {
    const v = values[i.orderItemId];
    if (!v || v.quantity === null) return false;
    const reason = v.quantity < i.quantity ? v.reason.trim() : '';
    return v.quantity !== i.actualQuantity || reason !== (v.quantity < i.quantity ? (i.shortageReason ?? '') : '');
  });
  const reasonBad = rows.some(({ item: i }) => {
    const v = values[i.orderItemId];
    return v && v.quantity !== null && v.quantity < i.quantity && Boolean(shortageReasonError(v.reason));
  });

  const submit = async () => {
    if (!check.ok) return;
    setError(null);
    if (changed.length > 0) {
      const inputs: PurchaseItemInput[] = changed.map(({ item: i }) => {
        const v = values[i.orderItemId];
        const quantity = v.quantity as number;
        return { orderItemId: i.orderItemId, actualQuantity: quantity, shortageReason: quantity < i.quantity ? v.reason.trim() : null };
      });
      const saved = await saveItems(inputs);
      if (!saved) {
        setError('구매 수량을 저장하지 못했어요. 구매 수량 칸의 안내를 확인해 주세요.');
        return;
      }
    }
    const outcome = await state.review([target], { type: 'SHORTAGE', orderItemIds: check.orderItemIds });
    if (outcome.ok) showToast('부족분을 구매 수량으로 설명했어요');
    else if (outcome.error !== null) setError(receiptErrorText(outcome.error));
  };

  const message = check.ok
    ? `덜 산 ${check.orderItemIds.length}개 품목으로 부족 ${shortageOf(item)}잔을 설명해요.`
    : check.why === 'UNRECORDED'
      ? '같은 메뉴를 주문한 모든 품목의 실제 수량을 정해 주세요.'
      : check.why === 'SUM'
        ? `덜 산 수량 합 ${check.recorded}잔이 영수증 부족분 ${check.expected}잔과 같아야 해요.`
        : '덜 산 품목마다 사지 못한 이유를 적어 주세요.';

  return (
    <div>
      <p className={s.formTitle}>누구 몫을 몇 잔 덜 샀나요?</p>
      {rows.map(({ participant, item: i }) => {
        const v = values[i.orderItemId] ?? { quantity: i.actualQuantity, reason: i.shortageReason ?? '' };
        const short = v.quantity !== null && v.quantity < i.quantity;
        return (
          <div key={i.orderItemId} className={s.splitRow}>
            <div className={s.splitTop}>
              <b>{participant.nickname}{participant.host ? ' (나)' : ''}</b>
              <span>주문 {i.quantity}잔</span>
            </div>
            <Stepper label={`${participant.nickname} 실제 구매 수량`} value={v.quantity} unknown={v.quantity === null} min={0} max={i.quantity}
              onChange={(next) => setValues((all) => ({ ...all, [i.orderItemId]: { ...v, quantity: next } }))} />
            {short && (
              <Field label="사지 못한 이유" value={v.reason} maxLength={120} placeholder="예: 품절, 재료 소진"
                onChange={(e) => setValues((all) => ({ ...all, [i.orderItemId]: { ...v, reason: e.target.value } }))}
                error={shortageReasonError(v.reason)} />
            )}
          </div>
        );
      })}
      <p className={`${s.check} ${check.ok ? s.checkOk : s.checkBad}`}>{message}</p>
      {changed.length > 0 && <p className={s.muted}>설명을 저장하면 바꾼 실제 구매 수량 {changed.length}개도 함께 저장돼요.</p>}
      {error && <Callout tone="danger" icon="alert">{error}</Callout>}
      <Button size="sm" disabled={busy || !check.ok || reasonBad} aria-busy={state.busy === 'review'} onClick={() => void submit()}>
        {changed.length > 0 ? '수량 저장하고 부족분 설명' : '부족분 설명 저장'}
      </Button>
    </div>
  );
}

function NoteForm({ busy, placeholder, onSubmit, label = '설명', submitLabel = '설명 저장' }: {
  busy: boolean;
  placeholder: string;
  onSubmit: (note: string) => Promise<Outcome<unknown>>;
  label?: string;
  submitLabel?: string;
}) {
  const { showToast } = useToast();
  const [note, setNote] = useState('');
  const [error, setError] = useState<string | null>(null);
  const length = note.trim().length;
  const submit = async () => {
    setError(null);
    const outcome = await onSubmit(note.trim());
    if (outcome.ok) {
      setNote('');
      showToast('검토 내용을 저장했어요');
    } else if (outcome.error !== null) {
      setError(receiptErrorText(outcome.error));
    }
  };
  return (
    <div className={s.box}>
      <Field label={label} multiline rows={2} value={note} placeholder={placeholder} onChange={(e) => setNote(e.target.value)}
        hint={`${length}/${REVIEW_NOTE_MAX}`} error={length > REVIEW_NOTE_MAX ? `${REVIEW_NOTE_MAX}자까지 쓸 수 있어요` : undefined} />
      {error && <Callout tone="danger" icon="alert">{error}</Callout>}
      <Button size="sm" disabled={busy || length === 0 || length > REVIEW_NOTE_MAX} onClick={() => void submit()}>{submitLabel}</Button>
    </div>
  );
}

function describeReview(review: StoredReview, nicknames: Map<number, string>): string {
  switch (review.type) {
    case 'NOTE':
      return review.note;
    case 'GROUP_NOTE':
      return `공통 설명: ${review.note}`;
    case 'SHORTAGE':
      return `부족 ${review.shortageQuantity}잔 — ${review.items
        .map((i) => `${nicknames.get(i.orderItemId) ?? '참여자'} ${i.orderedQuantity - i.actualQuantity}잔(${i.shortageReason})`)
        .join(', ')}`;
  }
}

function ReviewedBox({ review, nicknames, canEdit, busy, onClear }: {
  review: StoredReview;
  nicknames: Map<number, string>;
  canEdit: boolean;
  busy: boolean;
  onClear: () => Promise<Outcome<unknown>>;
}) {
  const { showToast } = useToast();
  const [error, setError] = useState<string | null>(null);
  const clear = async () => {
    setError(null);
    const outcome = await onClear();
    if (outcome.ok) showToast(review.type === 'GROUP_NOTE' ? '이 항목의 공통 설명을 지웠어요' : '검토 내용을 지웠어요');
    else if (outcome.error !== null) setError(receiptErrorText(outcome.error));
  };
  return (
    <>
      <div className={s.reviewed}>
        <Icon name="check" size={14} />
        <p>{describeReview(review, nicknames)}</p>
        {canEdit && <button type="button" className={s.linkBtn} disabled={busy} onClick={() => void clear()}>지우기</button>}
      </div>
      {error && <Callout tone="danger" icon="alert">{error}</Callout>}
    </>
  );
}

const SOURCE_BADGE: Partial<Record<AnalysisLine['source'], string>> = { HOST: '직접 고침' };

function LineCard({ line, snapshot, state, canEdit, busy, withReview }: CardProps & { line: AnalysisLine; withReview: boolean }) {
  const [editing, setEditing] = useState(false);
  const needs = lineNeedsReview(line);
  const target: ReviewTarget = { type: 'LINE', lineNo: line.lineNo };
  const linked = line.targetKey ? snapshot.comparisonItems.find((i) => i.targetKey === line.targetKey) : undefined;
  const candidates = line.candidateKeys
    .map((key) => snapshot.comparisonItems.find((i) => i.targetKey === key))
    .filter((i): i is ComparisonItem => Boolean(i));
  const status = line.matchStatus === 'MATCHED'
    ? `연결: ${linked ? `${linked.menuName}${optionLabel(linked) ? ` (${optionLabel(linked)})` : ''}` : '주문 품목'}`
    : line.matchStatus === 'EXCLUDED'
      ? '비교에서 뺐어요'
      : line.candidateScope === 'SUBSET' && candidates.length
        ? `어느 주문인지 확실하지 않아요. 후보: ${candidates.map((c) => `${c.menuName}${optionLabel(c) ? ` (${optionLabel(c)})` : ''}`).join(', ')}`
        : line.candidateScope === 'NONE'
          ? '주문에 없는 품목일 수 있어요'
          : '어느 주문의 품목인지 알 수 없어요';
  const tone = needs ? (line.review ? s.cardDone : s.cardNeed) : s.cardPlain;
  const cls = line.matchStatus === 'EXCLUDED' ? 'EXCLUDED' : line.matchStatus === 'MATCHED' ? 'MATCH' : 'LINE';

  return (
    <div className={`${s.card} ${withReview ? tone : s.cardPlain}`}>
      <div className={s.cardHead}>
        <span className={`${s.cls} ${s[`c_${cls}`]}`}>{line.matchStatus === 'MATCHED' ? '연결됨' : line.matchStatus === 'EXCLUDED' ? '제외' : '미식별'}</span>
        {SOURCE_BADGE[line.source] && <Badge tone="edited">{SOURCE_BADGE[line.source]}</Badge>}
        {withReview && needs && (
          <span className={s.cardState}>{line.review ? <><Icon name="check" size={14} /> 검토함</> : '검토 필요'}</span>
        )}
      </div>
      <div className={s.itemName}>
        <b>{lineTitle(line)}</b>
        <span>{status}</span>
      </div>
      {line.rawText && <p className={s.raw}>{line.rawText}</p>}
      {line.kind === 'ITEM' && line.source !== 'SYSTEM' && (
        <div className={s.fields}>
          <span>온도 <b>{line.temperature ?? '–'}</b></span>
          <span>사이즈 <b>{line.sizeLabel ?? '–'}</b></span>
          <span>옵션 <b>{line.options === null ? '읽지 못함' : line.options.length ? line.options.join(', ') : '없음'}</b></span>
          <span>수량 <b>{line.quantity ?? '읽지 못함'}</b></span>
        </div>
      )}
      {line.issues.length > 0 && <div className={s.issues}>{line.issues.map((i) => <span key={i}>{ISSUE_LABEL[i]}</span>)}</div>}
      {withReview && needs && line.review && (
        <ReviewedBox review={line.review} nicknames={new Map()} canEdit={canEdit} busy={busy} onClear={() => state.review([target], null)} />
      )}
      {withReview && needs && !line.review && canEdit && !editing && (
        <div className={s.form}>
          <NoteForm busy={busy} placeholder="예: 다른 손님의 주문이 같이 찍혔어요"
            onSubmit={(note) => state.review([target], { type: 'NOTE', note })} />
        </div>
      )}
      {canEdit && line.source !== 'SYSTEM' && (
        editing
          ? <LineEditor line={line} snapshot={snapshot} state={state} busy={busy} onDone={() => setEditing(false)} />
          : <button type="button" className={s.linkBtn} disabled={busy} onClick={() => setEditing(true)}><Icon name="edit" size={14} /> 읽은 내용 고치기</button>
      )}
    </div>
  );
}

type MatchMode = LineMatch['mode'];

/**
 * 줄 수정의 처음 연결 방식. 제외한 줄은 제외, 담당자가 연결한 줄은 그 품목 직접 고르기, 담당자가 보류한 줄은 보류,
 * AI가 읽은 그대로인 줄은 다시 찾기(AI가 쓴 방식)다.
 */
function initialMode(line: AnalysisLine, snapshot: AnalysisSnapshot, saved: MatchMode | null): MatchMode {
  if (saved === 'SELECT') return line.targetKey && snapshot.comparisonItems.some((i) => i.targetKey === line.targetKey) ? 'SELECT' : 'AUTO';
  if (saved) return saved;
  if (line.matchStatus === 'EXCLUDED') return 'EXCLUDE';
  if (line.source !== 'HOST') return 'AUTO';
  if (line.matchStatus === 'MATCHED') {
    return line.targetKey && snapshot.comparisonItems.some((i) => i.targetKey === line.targetKey) ? 'SELECT' : 'AUTO';
  }
  return 'UNRESOLVED';
}

function LineEditor({ line, snapshot, state, busy, onDone }: {
  line: AnalysisLine;
  snapshot: AnalysisSnapshot;
  state: ReceiptState;
  busy: boolean;
  onDone: () => void;
}) {
  const { showToast } = useToast();
  const [name, setName] = useState(line.normalizedMenuName ?? '');
  const [temperature, setTemperature] = useState<Temperature | 'NONE'>(line.temperature ?? 'NONE');
  const [size, setSize] = useState(line.sizeLabel ?? '');
  const [options, setOptions] = useState(line.options?.join(', ') ?? '');
  const [optionsTouched, setOptionsTouched] = useState(false);
  const [quantity, setQuantity] = useState(line.quantity === null ? '' : String(line.quantity));
  // 지금의 연결 방식에서 시작한다. 수량만 고쳐도 직접 고른 연결·제외·보류가 풀리지 않는다.
  // 이 화면에서 저장한 방식이 있으면 그 방식(AUTO로 저장해 연결된 줄도 AUTO), 없으면 지금 상태에서 추정한다
  const [mode, setMode] = useState<MatchMode>(() => initialMode(line, snapshot, state.savedMode(line)));
  const [selected, setSelected] = useState(line.targetKey ?? '');
  const [error, setError] = useState<string | null>(null);
  const choices = snapshot.comparisonItems;

  const optionList = options.split(',').map((o) => o.trim()).filter(Boolean);
  const qty = quantity === '' ? null : Number(quantity);
  const problems = [
    name.trim().length > LINE_LIMITS.text && `메뉴명은 ${LINE_LIMITS.text}자까지 쓸 수 있어요`,
    size.trim().length > LINE_LIMITS.text && `사이즈는 ${LINE_LIMITS.text}자까지 쓸 수 있어요`,
    optionList.length > LINE_LIMITS.options && `옵션은 ${LINE_LIMITS.options}개까지 쓸 수 있어요`,
    optionList.some((o) => o.length > LINE_LIMITS.option) && `옵션 하나는 ${LINE_LIMITS.option}자까지 쓸 수 있어요`,
    qty !== null && (!Number.isInteger(qty) || qty < LINE_LIMITS.minQuantity || qty > LINE_LIMITS.maxQuantity)
      && `수량은 ${LINE_LIMITS.minQuantity}~${LINE_LIMITS.maxQuantity}잔으로 적어 주세요`,
    mode === 'SELECT' && !selected && '연결할 주문 품목을 골라 주세요',
  ].filter((p): p is string => Boolean(p));

  const submit = async () => {
    setError(null);
    let match: LineMatch;
    if (mode === 'SELECT') {
      const item = choices.find((c) => c.targetKey === selected);
      if (!item) return;
      match = { mode: 'SELECT', menuId: item.menuId, optionIds: item.optionIds };
    } else {
      match = { mode } as LineMatch;
    }
    const change: LineChange = {
      lineNo: line.lineNo,
      normalizedMenuName: name.trim() || null,
      temperature: temperature === 'NONE' ? null : temperature,
      sizeLabel: size.trim() || null,
      // 손대지 않았고 원래 읽지 못한 옵션이면 그대로 null(읽지 못함), 그 밖에는 입력한 목록([]는 옵션 없음)
      options: optionList.length ? optionList : line.options === null && !optionsTouched ? null : [],
      quantity: qty,
      match,
    };
    const outcome = await state.editLines([change]);
    if (outcome.ok) {
      const { released } = outcome.value;
      showToast(released > 0 ? `고친 내용으로 다시 비교했어요. 검토 ${released}개가 풀려 다시 확인해야 해요` : '고친 내용으로 다시 비교했어요');
      onDone();
    } else if (outcome.error !== null) {
      setError(receiptErrorText(outcome.error));
    }
  };

  return (
    <div className={s.form}>
      <p className={s.formTitle}>읽은 내용 고치기</p>
      <Field label="메뉴명" value={name} onChange={(e) => setName(e.target.value)} placeholder="예: 카페 아메리카노" />
      <Segmented size="sm" label="온도" value={temperature} onChange={setTemperature}
        options={[{ value: 'NONE', label: '없음' }, { value: 'HOT', label: 'HOT' }, { value: 'ICE', label: 'ICE' }]} />
      <Field label="사이즈" value={size} onChange={(e) => setSize(e.target.value)} placeholder="영수증에 적힌 대로(없으면 비워 두기)" />
      <Field label="옵션" value={options} onChange={(e) => { setOptions(e.target.value); setOptionsTouched(true); }}
        placeholder="쉼표로 구분(없으면 비워 두기)" />
      <Field label="수량" inputMode="numeric" value={quantity} onChange={(e) => setQuantity(e.target.value.replace(/[^0-9]/g, '').slice(0, 3))}
        placeholder="읽지 못했으면 비워 두기" suffix="잔" />
      <div className={s.radios} role="radiogroup" aria-label="주문과 연결하는 방법">
        <label className={s.radio}>
          <input type="radio" name={`m-${line.lineNo}`} checked={mode === 'AUTO'} onChange={() => setMode('AUTO')} />
          <span>고친 내용으로 다시 찾기<small>메뉴명·온도·사이즈·옵션이 한 주문과 확실히 맞을 때만 연결해요</small></span>
        </label>
        <label className={s.radio}>
          <input type="radio" name={`m-${line.lineNo}`} checked={mode === 'SELECT'} onChange={() => setMode('SELECT')} disabled={choices.length === 0} />
          <span>주문 품목 직접 고르기<small>이 줄이 어느 주문 품목인지 알 때</small></span>
        </label>
        {mode === 'SELECT' && (
          <label className={s.select}>
            연결할 품목
            <select value={selected} onChange={(e) => setSelected(e.target.value)}>
              <option value="">고르기</option>
              {choices.map((c) => (
                <option key={c.targetKey} value={c.targetKey}>
                  {c.menuName}{optionLabel(c) ? ` (${optionLabel(c)})` : ''}{c.kind === 'EXTRA' ? ' · 주문에 없음' : ` · 주문 ${c.orderedQuantity}잔`}
                </option>
              ))}
            </select>
          </label>
        )}
        <label className={s.radio}>
          <input type="radio" name={`m-${line.lineNo}`} checked={mode === 'UNRESOLVED'} onChange={() => setMode('UNRESOLVED')} />
          <span>판단 보류<small>연결하지 않고 검토에서 설명해요</small></span>
        </label>
        <label className={s.radio}>
          <input type="radio" name={`m-${line.lineNo}`} checked={mode === 'EXCLUDE'} onChange={() => setMode('EXCLUDE')} />
          <span>비교에서 빼기<small>다른 손님 품목, 취소된 줄처럼 이번 주문과 관계없는 줄</small></span>
        </label>
      </div>
      {problems.length > 0 && <p className={`${s.check} ${s.checkBad}`}>{problems[0]}</p>}
      {error && <Callout tone="danger" icon="alert">{error}</Callout>}
      <div className={s.inline}>
        <Button size="sm" disabled={busy || problems.length > 0} aria-busy={state.busy === 'lines'} onClick={() => void submit()}>
          {state.busy === 'lines' ? '다시 비교하는 중…' : '고치고 다시 비교'}
        </Button>
        <Button size="sm" variant="ghost" disabled={busy} onClick={onDone}>취소</Button>
      </div>
    </div>
  );
}

/** 확인 불가 대상 2개 이상에 같은 설명을 한 번에 붙인다 */
function GroupNoteCard({ snapshot, state, busy }: { snapshot: AnalysisSnapshot; state: ReceiptState; busy: boolean }) {
  const candidates: { id: string; target: ReviewTarget; label: string }[] = [
    ...snapshot.comparisonItems.filter((i) => groupEligibleItem(i) && !i.review).map((i) => ({
      id: `C${i.targetKey}`,
      target: { type: 'COMPARISON', targetKey: i.targetKey } as ReviewTarget,
      label: `${i.menuName}${optionLabel(i) ? ` (${optionLabel(i)})` : ''} · 수량 확인 불가`,
    })),
    ...snapshot.lines.filter((l) => lineNeedsReview(l) && !l.review).map((l) => ({
      id: `L${l.lineNo}`,
      target: { type: 'LINE', lineNo: l.lineNo } as ReviewTarget,
      label: `${lineTitle(l)} · 미식별 줄`,
    })),
  ];
  const [picked, setPicked] = useState<string[]>([]);
  if (candidates.length < 2) return null;
  const chosen = candidates.filter((c) => picked.includes(c.id));
  return (
    <div className={s.form}>
      <p className={s.formTitle}>같은 원인이면 한 번에 설명해요</p>
      <div className={s.pickList}>
        {candidates.map((c) => (
          <label key={c.id}>
            <input type="checkbox" checked={picked.includes(c.id)}
              onChange={(e) => setPicked((ids) => (e.target.checked ? [...ids, c.id] : ids.filter((x) => x !== c.id)))} />
            {c.label}
          </label>
        ))}
      </div>
      {chosen.length >= 2 ? (
        <NoteForm busy={busy} label={`공통 설명 (${chosen.length}개)`} submitLabel="공통 설명 저장" placeholder="예: 영수증 아래쪽 인쇄가 흐려요"
          onSubmit={async (note) => {
            const outcome = await state.review(chosen.map((c) => c.target), { type: 'GROUP_NOTE', note } as ReviewResolution);
            if (outcome.ok) setPicked([]);
            return outcome;
          }} />
      ) : (
        <p className={s.muted}>설명할 항목을 2개 이상 골라 주세요.</p>
      )}
    </div>
  );
}
