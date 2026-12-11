/**
 * 영수증 이미지·AI 분석 API(담당자 전용). 계약은 백엔드 `ReceiptController`와
 * docs/design/receipt-analysis-{persistence,worker,review}.md.
 *
 * - 모든 경로는 `/recruitments/{id}/receipt…`라 공통 API 계층이 요청 단위 계정 확인을 적용한다.
 * - 등록과 분석 요청은 `Idempotency-Key`(UUID)가 필수다. 같은 요청을 다시 보낼 때(응답 유실 등)만 같은 키를 쓰고,
 *   새 이미지·새 분석은 새 키를 쓴다. 키를 만드는 시점은 호출하는 쪽이 정한다.
 * - 분석 결과는 구매를 자동으로 확정하지 않는다. AI 활용 확정은 담당자가 `confirmPurchase`에 분석과 두 버전을 보내야 한다.
 */
import { apiRequest } from './client';

// ── 영수증 ───────────────────────────────────────

export type ReceiptImageAvailability = 'AVAILABLE' | 'EXPIRED';

export interface ReceiptImageMeta {
  revision: number;
  availability: ReceiptImageAvailability;
  contentType: string;
  byteSize: number;
  width: number;
  height: number;
  uploadedAt: string;
  /** 이미지 파일 보관 기한 */
  expiresAt: string;
}

export type AnalysisStatus = 'PENDING' | 'RUNNING' | 'SUCCEEDED' | 'FAILED' | 'INVALIDATED';
export type AnalysisFailureCode =
  | 'TIMEOUT'
  | 'PROVIDER_UNAVAILABLE'
  | 'PROVIDER_REFUSED'
  | 'INVALID_RESPONSE'
  | 'IMAGE_UNREADABLE'
  | 'IMAGE_UNAVAILABLE'
  | 'WORKER_LOST';
export type AnalysisInvalidationCode = 'REPLACED' | 'PURCHASE_ENDED' | 'IMAGE_EXPIRED';

/** 현재 이미지 리비전의 가장 최근 분석 시도 */
export interface LatestAttempt {
  analysisId: number;
  status: AnalysisStatus;
  failureCode: AnalysisFailureCode | null;
  invalidationCode: AnalysisInvalidationCode | null;
}

/** `GET /receipt`. 영수증을 한 번도 등록하지 않았으면 `receiptId`·`image`가 null이고 `lastRevision`이 0이다 */
export interface ReceiptInfo {
  receiptId: number | null;
  /** 등록·교체 때 보내는 `expectedRevision`의 기준 */
  lastRevision: number;
  image: ReceiptImageMeta | null;
  latestAttempt: LatestAttempt | null;
  /** 현재 리비전의 최신 유효 성공본. 재분석 중이거나 재분석이 실패해도 이전 성공본이 남는다 */
  effectiveAnalysisId: number | null;
  /** 유효 성공본이 있고 구매 진행 중이며 진행 중인 재분석이 없을 때 참(수정·검토·AI 활용 확정 가능) */
  analysisEditable: boolean;
  /** 이 모집에서 더 요청할 수 있는 외부 분석 횟수 */
  remainingCalls: number;
}

export interface ReceiptRegistered {
  receiptId: number;
  revision: number;
  uploadedAt: string;
}

export interface AnalysisAccepted {
  analysisId: number;
  receiptRevision: number;
  status: AnalysisStatus;
}

/** 서버 기본 이미지 한도(application.yaml `miri.receipt.*`). 서버가 최종 판단하며 배포 설정으로 더 좁아질 수 있다 */
export const RECEIPT_IMAGE_LIMITS = {
  maxBytes: 5_242_880,
  minWidth: 128,
  minHeight: 64,
  maxSide: 6000,
  maxPixels: 12_000_000,
} as const;

/** 분석이 끝나지 않은 상태. 이 동안 2초 간격으로 상세를 조회한다(분석 요청 API 설명) */
export const isActiveAnalysis = (status: AnalysisStatus | undefined | null) => status === 'PENDING' || status === 'RUNNING';
export const ANALYSIS_POLL_MS = 2000;

const receiptBase = (id: number) => `/recruitments/${id}/receipt`;

export function fetchReceipt(id: number, signal?: AbortSignal) {
  return apiRequest<ReceiptInfo>(receiptBase(id), { signal });
}

/** 보관 중인 현재 이미지(JPEG·PNG). 서버가 다시 인코딩한 파일이며 메타데이터가 없다 */
export function fetchReceiptImage(id: number, revision: number, signal?: AbortSignal) {
  return apiRequest<Blob>(`${receiptBase(id)}/image`, {
    signal,
    query: new URLSearchParams({ revision: String(revision) }),
    responseType: 'blob',
    accept: 'image/jpeg, image/png, application/json',
  });
}

/**
 * 등록(`expectedRevision` 0, 201) 또는 교체(현재 `lastRevision`, 200). 교체하면 이전 이미지의 진행 중 분석은 무효가 되고
 * 새 리비전에 분석 결과가 생길 때까지 유효 성공본이 없다.
 */
export function uploadReceipt(id: number, image: Blob, fileName: string, expectedRevision: number, idempotencyKey: string) {
  const form = new FormData();
  form.append('image', image, fileName);
  form.append('expectedRevision', String(expectedRevision));
  return apiRequest<ReceiptRegistered>(receiptBase(id), {
    method: 'PUT',
    multipart: form,
    headers: { 'Idempotency-Key': idempotencyKey },
  });
}

/** 신규 접수·진행 중 재전송은 202, 끝난 같은 요청의 재전송은 200이다. 상태는 본문으로 판단한다 */
export function requestAnalysis(id: number, receiptRevision: number, idempotencyKey: string) {
  return apiRequest<AnalysisAccepted>(`${receiptBase(id)}/analyses`, {
    method: 'POST',
    json: { receiptRevision },
    headers: { 'Idempotency-Key': idempotencyKey },
  });
}

// ── 분석 상세 ─────────────────────────────────────

export type ExtractedKind = 'ITEM' | 'UNASSIGNED_OPTION' | 'UNREADABLE_REGION';
export type Temperature = 'HOT' | 'ICE';
export type ExtractedIssue =
  | 'NAME_UNCLEAR'
  | 'TEMPERATURE_UNCLEAR'
  | 'SIZE_UNCLEAR'
  | 'OPTIONS_UNCLEAR'
  | 'QUANTITY_UNCLEAR'
  | 'OPTION_ATTACHMENT_UNCLEAR'
  | 'CROPPED_OR_BLURRED';
export type LineSource = 'MODEL' | 'HOST' | 'SYSTEM';
export type MatchStatus = 'MATCHED' | 'UNRESOLVED' | 'EXCLUDED';
export type CandidateScope = 'NONE' | 'SUBSET' | 'ALL';
export type ComparisonKind = 'ORDERED' | 'EXTRA';
export type ComparisonOutcome = 'MATCH' | 'MISMATCH' | 'UNKNOWN';
export type Coverage = 'COMPLETE' | 'PARTIAL' | 'UNREADABLE';

/** 저장된 검토. `type`별 모양은 receipt-analysis-review.md 4장 */
export type StoredReview =
  | { type: 'NOTE'; note: string }
  | { type: 'GROUP_NOTE'; note: string; groupId: string }
  | {
    type: 'SHORTAGE';
    shortageQuantity: number;
    orderItemIds: number[];
    items: { orderItemId: number; orderedQuantity: number; actualQuantity: number; shortageReason: string }[];
    /** 같은 조합 구매 대상 전체의 주문·실제 수량(확정 때 다시 확인) */
    targets?: { orderItemId: number; orderedQuantity: number; actualQuantity: number }[];
  };

export interface AnalysisLine {
  lineNo: number;
  kind: ExtractedKind;
  source: LineSource;
  rawText: string | null;
  rawItemName: string | null;
  normalizedMenuName: string | null;
  temperature: Temperature | null;
  sizeLabel: string | null;
  /** null은 옵션을 읽지 못함, []는 추가 옵션 없음 */
  options: string[] | null;
  /** 할당 가능한 수량(수량을 읽지 못한 줄, 비품목 줄은 null) */
  quantity: number | null;
  issues: ExtractedIssue[];
  matchStatus: MatchStatus;
  /** 연결된 비교 항목(MATCHED일 때) */
  targetKey: string | null;
  candidateScope: CandidateScope | null;
  candidateKeys: string[];
  review: StoredReview | null;
  reviewedAt: string | null;
}

export interface ComparisonItem {
  targetKey: string;
  kind: ComparisonKind;
  menuId: number;
  optionIds: number[];
  menuName: string;
  optionLabels: { optionId: number; groupName: string; optionName: string }[];
  /** 사전 주문 수량(추가 조합은 0) */
  orderedQuantity: number;
  /** 영수증에서 확인된 최소 수량 */
  knownQuantity: number;
  /** 영수증 수량. 확인할 수 없으면 null */
  receiptQuantity: number | null;
  result: ComparisonOutcome;
  review: StoredReview | null;
  reviewedAt: string | null;
}

export interface AnalysisSnapshot {
  lines: AnalysisLine[];
  comparisonItems: ComparisonItem[];
}

export interface AnalysisResult {
  coverage: Coverage;
  comparisonVersion: number;
  editVersion: number;
  /** AI가 처음 읽은 결과(바뀌지 않음) */
  initial: AnalysisSnapshot;
  /** 담당자의 수정·검토가 반영된 최신본 */
  current: AnalysisSnapshot;
}

/** `GET /receipt/analyses/{id}`. 현재 리비전의 최신 유효 성공본만 `result`가 있다 */
export interface AnalysisDetail {
  analysisId: number;
  receiptRevision: number;
  status: AnalysisStatus;
  effective: boolean;
  failureCode: AnalysisFailureCode | null;
  invalidationCode: AnalysisInvalidationCode | null;
  requestedAt: string;
  startedAt: string | null;
  finishedAt: string | null;
  result: AnalysisResult | null;
}

export function fetchAnalysis(id: number, analysisId: number, signal?: AbortSignal) {
  return apiRequest<AnalysisDetail>(`${receiptBase(id)}/analyses/${analysisId}`, { signal });
}

export type LineMatch =
  | { mode: 'AUTO' }
  | { mode: 'SELECT'; menuId: number; optionIds: number[] }
  | { mode: 'UNRESOLVED' }
  | { mode: 'EXCLUDE' };

/** 줄 수정. 모든 필드를 보내며 읽히지 않은 값은 null이다 */
export interface LineChange {
  lineNo: number;
  normalizedMenuName: string | null;
  temperature: Temperature | null;
  sizeLabel: string | null;
  options: string[] | null;
  quantity: number | null;
  match: LineMatch;
}

export interface AnalysisVersion {
  receiptRevision: number;
  expectedEditVersion: number;
}

/** 수정과 재비교를 한 번에 반영한다. 근거가 바뀐 대상의 검토는 서버가 해제한다. 값이 같으면 버전이 그대로다 */
export function editAnalysisLines(id: number, analysisId: number, version: AnalysisVersion, lines: LineChange[]) {
  return apiRequest<AnalysisDetail>(`${receiptBase(id)}/analyses/${analysisId}/lines`, {
    method: 'PATCH',
    json: { ...version, lines },
  });
}

export type ReviewTarget = { type: 'LINE'; lineNo: number } | { type: 'COMPARISON'; targetKey: string };
export type ReviewResolution =
  | { type: 'NOTE'; note: string }
  | { type: 'GROUP_NOTE'; note: string }
  | { type: 'SHORTAGE'; orderItemIds: number[] }
  | null;

/** 검토 저장. `resolution: null`이면 대상의 검토를 지운다 */
export function reviewAnalysis(id: number, analysisId: number, version: AnalysisVersion, targets: ReviewTarget[], resolution: ReviewResolution) {
  return apiRequest<AnalysisDetail>(`${receiptBase(id)}/analyses/${analysisId}/reviews`, {
    method: 'PATCH',
    json: { ...version, targets, resolution },
  });
}

/** 검토 메모 길이(앞뒤 공백 제거 후) */
export const REVIEW_NOTE_MAX = 500;

/** 브라우저가 지원하면 crypto.randomUUID, 아니면 getRandomValues로 v4 UUID를 만든다 */
export function newIdempotencyKey(): string {
  if (typeof crypto.randomUUID === 'function') return crypto.randomUUID();
  const bytes = crypto.getRandomValues(new Uint8Array(16));
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = [...bytes].map((b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}
