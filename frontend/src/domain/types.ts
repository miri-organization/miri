/**
 * 미리(MIRI) 도메인 타입
 * 명세: docs/spec/REQUIREMENTS.md, PERMISSION_MATRIX.md (v0.4)
 * 상태·역할·결과처럼 실제 화면이 쓰는 공통 타입과, 샘플 데이터(mock/sampleData)·프로토타입(구매 관리·영수증) 전용
 * 타입(Recruitment, Order 등)이 함께 있다. 서버 응답 타입은 src/api/*에 둔다.
 */

/** 모집 상태 6종 */
export type RecruitmentStatus =
  | 'OPEN'
  | 'CLOSED'
  | 'PURCHASING'
  | 'PURCHASE_CONFIRMED'
  | 'COMPLETED'
  | 'CANCELLED';

/** 모집글 기준 사용자 역할 */
export type Role = 'GUEST' | 'MEMBER' | 'PARTICIPANT' | 'HOST';

/** 실제 구매 수량에서 도출되는 구매 결과 4종 */
export type PurchaseResult = 'UNCONFIRMED' | 'FULL' | 'PARTIAL' | 'NONE';

/** AI 분석 사용자 표시 상태 5종 */
export type AnalysisState = 'NOT_REGISTERED' | 'READY' | 'ANALYZING' | 'DONE' | 'FAILED';

/** AI 비교 결과 3종 */
export type ComparisonResult = 'MATCH' | 'MISMATCH' | 'UNKNOWN';

/** 구매 확인 경로 */
export type ConfirmPath = 'AI' | 'MANUAL';

/** 종료 유형: 일반 픽업 완료 / 전달할 참여자 음료 없음 */
export type CompletionType = 'PICKED_UP' | 'NO_DRINKS';

/** 참여자에게 공개되는 AI 분석 활용 여부 */
export type AnalysisUsage = 'USED' | 'NO_RECEIPT' | 'FAILED' | 'NOT_USED';

export interface Member {
  id: string;
  nickname: string;
}

export interface CurrentUser extends Member {
  email: string;
}

export interface Notice {
  body: string;
  updatedAt: string; // ISO
}

export interface OrderItem {
  id: string;
  menu: string;
  option: string;
  quantity: number;
  /** null = 미확인, 0 = 미구매로 명시 기록 */
  actualQuantity: number | null;
  /** 실제 구매 수량이 주문 수량보다 적을 때의 사유 */
  shortReason?: string;
}

export interface Order {
  member: Member;
  isHost: boolean;
  items: OrderItem[];
  /** 요청 금액(원). null = 미입력. 담당자 본인은 항상 null */
  requestedAmount: number | null;
  /** 금액 입력 후 구매 수량이 바뀌어 재확인이 필요한 상태 */
  amountNeedsRecheck?: boolean;
}

export interface Recruitment {
  id: string;
  title: string;
  cafe: string;
  pickupPlace: string;
  deadlineAt: string; // ISO
  returnAt: string; // ISO
  maxQuantity: number;
  orderedQuantity: number;
  status: RecruitmentStatus;
  host: Member;
  createdAt: string;
  notice?: Notice;
  cancelReason?: string;
  cancelledAt?: string;
  completionType?: CompletionType;
  completedAt?: string;
  confirmedAt?: string;
  analysisUsage?: AnalysisUsage;
  /** 데모: PARTICIPANT 역할로 볼 때 '나'로 간주하는 참여자 */
  viewerMemberId?: string;
}

export interface ExtractedLine {
  id: string;
  /** 영수증에서 읽은 원문 */
  rawName: string;
  quantity: number | null;
  /** 매칭된 사전 주문 메뉴 키(menu + option). null = 매칭 없음 */
  matchedKey: string | null;
  result: ComparisonResult;
  /** 불일치 세부 */
  detail?: string;
  /** 담당자가 수정했는지 여부 (최초 AI 결과와 구분) */
  edited?: boolean;
}

export interface ReceiptAnalysis {
  state: AnalysisState;
  callsUsed: number;
  callLimit: number;
  analyzedAt?: string;
  lines: ExtractedLine[];
}

export interface MenuSummary {
  key: string;
  menu: string;
  option: string;
  quantity: number;
  members: string[];
}

export type ActivityRelation = 'HOSTED' | 'JOINED';

export interface ActivityEntry {
  recruitmentId: string;
  relation: ActivityRelation;
  myQuantity: number;
}
