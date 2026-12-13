/**
 * 영수증 분석 결과의 화면용 계산. 판정(일치·불일치·확인 불가)과 검토 규칙은 서버가 정하고, 여기서는 서버 값을
 * 화면 분류로 나누거나 기존 구매 API에 넣을 값을 미리 계산만 한다(receipt-analysis-review.md, receipt-comparison.md).
 */
import type {
  AnalysisFailureCode,
  AnalysisInvalidationCode,
  AnalysisLine,
  AnalysisSnapshot,
  ComparisonItem,
  ExtractedIssue,
  ReviewTarget,
} from '../api/receipt';
import type { PurchaseSheet, PurchaseSheetItem, PurchaseSheetParticipant } from '../api/purchase';

/** 비교 항목의 화면 분류 */
export type ItemClass = 'MATCH' | 'SHORTAGE' | 'EXCESS' | 'EXTRA' | 'UNKNOWN';

export function classifyItem(item: ComparisonItem): ItemClass {
  if (item.result === 'MATCH') return 'MATCH';
  if (item.result === 'UNKNOWN') return 'UNKNOWN';
  if (item.kind === 'EXTRA') return 'EXTRA';
  if (item.receiptQuantity !== null && item.receiptQuantity < item.orderedQuantity) return 'SHORTAGE';
  return 'EXCESS';
}

export const ITEM_CLASS_LABEL: Record<ItemClass, string> = {
  MATCH: '일치',
  SHORTAGE: '부족',
  EXCESS: '초과',
  EXTRA: '주문에 없음',
  UNKNOWN: '확인 불가',
};

/** 영수증에서 확인된 부족 수량(부족 항목만) */
export const shortageOf = (item: ComparisonItem) =>
  item.receiptQuantity === null ? 0 : Math.max(0, item.orderedQuantity - item.receiptQuantity);

/** 검토 대상: 미연결 줄(판독 누락 줄 포함)과 불일치·확인 불가 비교 항목 */
export const lineNeedsReview = (line: AnalysisLine) => line.matchStatus === 'UNRESOLVED';
export const itemNeedsReview = (item: ComparisonItem) => item.result === 'MISMATCH' || item.result === 'UNKNOWN';

export interface ReviewTally {
  total: number;
  reviewed: number;
  remaining: number;
}

export function reviewTally(snapshot: AnalysisSnapshot): ReviewTally {
  const targets = [
    ...snapshot.lines.filter(lineNeedsReview).map((l) => l.review),
    ...snapshot.comparisonItems.filter(itemNeedsReview).map((i) => i.review),
  ];
  const reviewed = targets.filter((r) => r !== null).length;
  return { total: targets.length, reviewed, remaining: targets.length - reviewed };
}

export const targetId = (target: ReviewTarget) => (target.type === 'LINE' ? `L${target.lineNo}` : `C${target.targetKey}`);

/** 검토가 있는 대상의 ID 집합(수정 뒤 해제된 검토를 세는 데 쓴다) */
export function reviewedTargetIds(snapshot: AnalysisSnapshot): Set<string> {
  const ids = new Set<string>();
  for (const l of snapshot.lines) if (lineNeedsReview(l) && l.review) ids.add(`L${l.lineNo}`);
  for (const i of snapshot.comparisonItems) if (itemNeedsReview(i) && i.review) ids.add(`C${i.targetKey}`);
  return ids;
}

/** 공통 설명(GROUP_NOTE)을 붙일 수 있는 대상: 확인 불가 항목과 미연결 줄 */
export const groupEligibleItem = (item: ComparisonItem) => item.result === 'UNKNOWN';

/** 부족분 설명(SHORTAGE)을 붙일 수 있는 항목: 주문 조합이고 확정된 영수증 수량이 주문보다 적다 */
export const shortageEligible = (item: ComparisonItem) =>
  item.kind === 'ORDERED' && item.result === 'MISMATCH' && item.receiptQuantity !== null && item.receiptQuantity < item.orderedQuantity;

export function counts(snapshot: AnalysisSnapshot): Record<ItemClass, number> & { unresolvedLines: number } {
  const acc: Record<ItemClass, number> = { MATCH: 0, SHORTAGE: 0, EXCESS: 0, EXTRA: 0, UNKNOWN: 0 };
  for (const item of snapshot.comparisonItems) acc[classifyItem(item)] += 1;
  return { ...acc, unresolvedLines: snapshot.lines.filter(lineNeedsReview).length };
}

/** 메뉴·옵션 조합 키. 구매 시트 품목과 비교 항목을 같은 기준(메뉴 ID + 정렬된 옵션 ID)으로 잇는다 */
export const comboKey = (menuId: number, optionIds: number[]) => `${menuId}:${[...optionIds].sort((a, b) => a - b).join(',')}`;
export const sheetItemCombo = (item: PurchaseSheetItem) => comboKey(item.menuId, item.options.map((o) => o.optionId));
export const comparisonCombo = (item: ComparisonItem) => comboKey(item.menuId, item.optionIds);

export interface ComboRow {
  participant: PurchaseSheetParticipant;
  item: PurchaseSheetItem;
}

/** 비교 항목과 같은 조합의 구매 대상 주문 품목(결제 필수 모집은 시트가 이미 구매 대상만 담는다) */
export function comboRows(sheet: PurchaseSheet, item: ComparisonItem): ComboRow[] {
  const key = comparisonCombo(item);
  return sheet.participants.flatMap((participant) =>
    participant.items.filter((i) => sheetItemCombo(i) === key).map((i) => ({ participant, item: i })));
}

export type PrefillSkip = 'SPLIT' | 'UNKNOWN';

export interface PrefillPlan {
  /** 주문 품목 ID → 채울 실제 구매 수량 */
  quantities: Record<number, number>;
  /** 영수증만으로 정할 수 없어 채우지 않은 항목 */
  skipped: { item: ComparisonItem; why: PrefillSkip }[];
}

/**
 * 영수증 결과로 "실제로 산 수량" 입력 칸에 채울 값. 저장은 하지 않으며 담당자가 확인하고 기존 구매 수량 저장으로 기록한다.
 *
 * - 일치: 같은 조합 품목 모두 주문 수량
 * - 초과: 주문 수량(실제 구매 수량은 주문 수량을 넘을 수 없다)
 * - 부족: 같은 조합 품목이 하나면 영수증 수량. 둘 이상이면 누구 몫을 덜 샀는지 영수증으로 알 수 없어 채우지 않는다
 * - 확인 불가: 채우지 않는다. 주문에 없는 품목은 실제 구매 수량과 관계가 없다
 */
export function prefillPlan(sheet: PurchaseSheet, snapshot: AnalysisSnapshot): PrefillPlan {
  const quantities: Record<number, number> = {};
  const skipped: PrefillPlan['skipped'] = [];
  for (const item of snapshot.comparisonItems) {
    if (item.kind !== 'ORDERED') continue;
    const rows = comboRows(sheet, item);
    if (rows.length === 0) continue;
    const kind = classifyItem(item);
    if (kind === 'UNKNOWN') {
      skipped.push({ item, why: 'UNKNOWN' });
    } else if (kind === 'SHORTAGE') {
      if (rows.length === 1) quantities[rows[0].item.orderItemId] = Math.min(rows[0].item.quantity, item.receiptQuantity ?? 0);
      else skipped.push({ item, why: 'SPLIT' });
    } else {
      for (const { item: i } of rows) quantities[i.orderItemId] = i.quantity;
    }
  }
  return { quantities, skipped };
}

export type ShortageCheck =
  | { ok: true; orderItemIds: number[] }
  | { ok: false; why: 'UNRECORDED' | 'SUM' | 'REASON'; expected: number; recorded: number };

/**
 * 부족분 설명을 보낼 수 있는지(서버 규칙과 같은 기준). 같은 조합 구매 대상 전체가 실제 구매 수량을 기록했고,
 * 덜 산 수량의 합이 영수증 부족분과 정확히 같으며, 덜 산 품목마다 사유가 있어야 한다. 덜 산 품목이 설명 대상이다.
 * `values`는 저장된 값 대신 검사할 값(입력 중인 값)이다.
 */
export function checkShortage(
  rows: ComboRow[],
  item: ComparisonItem,
  values?: Record<number, { quantity: number | null; reason: string }>,
): ShortageCheck {
  const expected = shortageOf(item);
  let recorded = 0;
  let unrecorded = false;
  let reasonMissing = false;
  const ids: number[] = [];
  for (const { item: i } of rows) {
    const value = values?.[i.orderItemId];
    const quantity = value ? value.quantity : i.actualQuantity;
    const reason = value ? value.reason.trim() : (i.shortageReason ?? '');
    if (quantity === null) {
      unrecorded = true;
      continue;
    }
    if (quantity < i.quantity) {
      recorded += i.quantity - quantity;
      ids.push(i.orderItemId);
      if (!reason) reasonMissing = true;
    }
  }
  if (unrecorded) return { ok: false, why: 'UNRECORDED', expected, recorded };
  if (recorded !== expected) return { ok: false, why: 'SUM', expected, recorded };
  if (reasonMissing) return { ok: false, why: 'REASON', expected, recorded };
  return { ok: true, orderItemIds: ids };
}

/** 줄 수정 입력 한도(서버 `ExtractedLineV1`) */
export const LINE_LIMITS = { text: 160, options: 16, option: 100, minQuantity: 1, maxQuantity: 999 } as const;

/** 서버 `String.length`(UTF-16 단위)와 같은 기준의 길이 */
export const textLength = (value: string) => value.length;

export function optionLabel(item: Pick<ComparisonItem, 'optionLabels'>) {
  return item.optionLabels.map((o) => o.optionName).join(', ');
}

/** 영수증 줄의 표시 이름 */
export function lineTitle(line: AnalysisLine): string {
  if (line.source === 'SYSTEM') return '읽지 못한 부분이 있습니다';
  if (line.kind === 'UNREADABLE_REGION') return '읽지 못한 영역';
  if (line.kind === 'UNASSIGNED_OPTION') return line.rawText ?? '품목을 알 수 없는 옵션';
  return line.normalizedMenuName ?? line.rawItemName ?? line.rawText ?? '이름을 읽지 못한 품목';
}

export const ISSUE_LABEL: Record<ExtractedIssue, string> = {
  NAME_UNCLEAR: '이름 불확실',
  TEMPERATURE_UNCLEAR: '온도 불확실',
  SIZE_UNCLEAR: '사이즈 불확실',
  OPTIONS_UNCLEAR: '옵션 불확실',
  QUANTITY_UNCLEAR: '수량 불확실',
  OPTION_ATTACHMENT_UNCLEAR: '옵션이 붙은 품목 불확실',
  CROPPED_OR_BLURRED: '잘리거나 흐림',
};

export const FAILURE_TEXT: Record<AnalysisFailureCode, string> = {
  TIMEOUT: '분석이 제시간에 끝나지 않았습니다.',
  PROVIDER_UNAVAILABLE: '분석 서비스에 연결하지 못했습니다.',
  PROVIDER_REFUSED: '이 이미지는 분석하지 못했습니다.',
  INVALID_RESPONSE: '분석 결과를 확인하지 못했습니다.',
  IMAGE_UNREADABLE: '영수증 글자를 읽지 못했습니다. 사진이 흐리거나 기울어졌을 수 있습니다.',
  IMAGE_UNAVAILABLE: '저장된 영수증 이미지를 열지 못했습니다.',
  WORKER_LOST: '분석이 제시간에 끝나지 않았습니다.',
};

export const INVALIDATION_TEXT: Record<AnalysisInvalidationCode, string> = {
  REPLACED: '영수증을 바꿔 이전 분석은 쓰지 않습니다.',
  PURCHASE_ENDED: '구매가 끝나 분석을 멈췄습니다.',
  IMAGE_EXPIRED: '이미지 보관 기간이 지나 분석을 멈췄습니다.',
};
