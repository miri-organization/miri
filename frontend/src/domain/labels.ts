import type {
  AnalysisState,
  AnalysisUsage,
  ComparisonResult,
  PurchaseResult,
  RecruitmentStatus,
  Role,
} from './types';

export const STATUS_LABEL: Record<RecruitmentStatus, string> = {
  OPEN: '모집 중',
  CLOSED: '모집 마감',
  PURCHASING: '구매 진행 중',
  PURCHASE_CONFIRMED: '구매 확인 완료',
  COMPLETED: '픽업 완료',
  CANCELLED: '모집 취소',
};

/** 상태 진행 순서 (취소 제외) */
export const STATUS_FLOW: RecruitmentStatus[] = [
  'OPEN',
  'CLOSED',
  'PURCHASING',
  'PURCHASE_CONFIRMED',
  'COMPLETED',
];

export const STATUS_STEP_LABEL: Record<RecruitmentStatus, string> = {
  OPEN: '모집',
  CLOSED: '마감',
  PURCHASING: '구매',
  PURCHASE_CONFIRMED: '확인',
  COMPLETED: '픽업',
  CANCELLED: '취소',
};

export const ROLE_LABEL: Record<Role, string> = {
  GUEST: '비로그인',
  MEMBER: '비참여 회원',
  PARTICIPANT: '참여자',
  HOST: '담당자',
};

export const RESULT_LABEL: Record<PurchaseResult, string> = {
  UNCONFIRMED: '미확인',
  FULL: '정상 구매',
  PARTIAL: '일부 구매',
  NONE: '미구매',
};

export const ANALYSIS_LABEL: Record<AnalysisState, string> = {
  NOT_REGISTERED: '미등록',
  READY: '분석 전',
  ANALYZING: '분석 중',
  DONE: '분석 완료',
  FAILED: '분석 실패',
};

export const COMPARISON_LABEL: Record<ComparisonResult, string> = {
  MATCH: '일치',
  MISMATCH: '불일치',
  UNKNOWN: '확인 불가',
};

export const USAGE_LABEL: Record<AnalysisUsage, string> = {
  USED: '영수증 분석 결과를 함께 확인해 구매 결과를 정했습니다.',
  NO_RECEIPT: '영수증 없이 담당자가 직접 확인했습니다.',
  FAILED: '영수증 분석에 실패해 담당자가 직접 확인했습니다.',
  NOT_USED: '분석 결과를 쓰지 않고 담당자가 직접 확인했습니다.',
};
