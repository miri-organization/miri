/**
 * 1차 디자인 프로토타입 예시 데이터 (모든 화면이 이 파일만 참조한다)
 * 이후 기능 단계에서 Mock 저장소로 교체할 예정이다.
 * 시각은 모두 한국 표준시(+09:00) 기준이며, 데모 기준 현재 시각은 DEMO_NOW 이다.
 */
import type {
  ActivityEntry,
  CurrentUser,
  Member,
  Order,
  ReceiptAnalysis,
  Recruitment,
} from '../domain/types';

export const DEMO_NOW = '2026-11-24T14:05:00+09:00';

/** 서비스 초기 적용 장소 */
export const SERVICE_AREA = 'AI공학관';

// ── 회원 ────────────────────────────────────────────
export const currentUser: CurrentUser = {
  id: 'u-me',
  nickname: '새벽코딩',
  email: 'dawn.coding@example.com',
};

const m = (id: string, nickname: string): Member => ({ id, nickname });

export const members = {
  me: { id: currentUser.id, nickname: currentUser.nickname },
  caffeine: m('u-01', '커피수혈러'),
  iceAll: m('u-02', '얼죽아'),
  decaf: m('u-03', '디카페인파'),
  window3f: m('u-04', '3층창가'),
  mintChoco: m('u-05', '민트초코단'),
  deadline: m('u-06', '과제마감중'),
  coldFoam: m('u-07', '바닐라콜드폼'),
  lab502: m('u-08', '502호연구실'),
} satisfies Record<string, Member>;

// ── 모집글 ──────────────────────────────────────────
export const recruitments: Recruitment[] = [
  {
    id: 'r-101',
    title: '4시 수업 전에 메가커피 같이 시켜요',
    cafe: '메가MGC커피 가천대역점',
    pickupPlace: 'AI공학관 1층 로비 자판기 옆',
    deadlineAt: '2026-11-24T14:20:00+09:00',
    returnAt: '2026-11-24T14:50:00+09:00',
    maxQuantity: 10,
    orderedQuantity: 9,
    status: 'OPEN',
    host: members.caffeine,
    createdAt: '2026-11-24T13:31:00+09:00',
    notice: {
      body: '카페 줄이 길어서 복귀가 10분쯤 늦어질 수 있어요. 도착하면 로비 자판기 옆 테이블에 이름표 붙여서 올려 둘게요.',
      updatedAt: '2026-11-24T14:02:00+09:00',
    },
    cancelReason: '갑자기 교수님 면담이 잡혀서 카페에 다녀올 수 없게 되었어요. 죄송합니다.',
    cancelledAt: '2026-11-24T14:12:00+09:00',
    confirmedAt: '2026-11-24T14:41:00+09:00',
    completedAt: '2026-11-24T14:58:00+09:00',
    completionType: 'PICKED_UP',
    analysisUsage: 'USED',
    viewerMemberId: 'u-me',
  },
  {
    id: 'r-102',
    title: '점심 먹고 컴포즈 가실 분',
    cafe: '컴포즈커피 가천대점',
    pickupPlace: 'AI공학관 4층 학생 라운지',
    deadlineAt: '2026-11-24T14:40:00+09:00',
    returnAt: '2026-11-24T15:10:00+09:00',
    maxQuantity: 12,
    orderedQuantity: 12,
    status: 'OPEN',
    host: members.deadline,
    createdAt: '2026-11-24T13:10:00+09:00',
  },
  {
    id: 'r-110',
    title: '세미나 끝나고 투썸 들러요',
    cafe: '투썸플레이스 가천대점',
    pickupPlace: 'AI공학관 2층 세미나실 앞',
    deadlineAt: '2026-11-24T14:14:00+09:00',
    returnAt: '2026-11-24T14:45:00+09:00',
    maxQuantity: 6,
    orderedQuantity: 4,
    status: 'OPEN',
    host: members.lab502,
    createdAt: '2026-11-24T13:40:00+09:00',
  },
  {
    id: 'r-105',
    title: '빽다방 원조커피 드실 분 구해요',
    cafe: '빽다방 가천대점',
    pickupPlace: 'AI공학관 6층 엘리베이터 앞',
    deadlineAt: '2026-11-24T15:30:00+09:00',
    returnAt: '2026-11-24T16:00:00+09:00',
    maxQuantity: 8,
    orderedQuantity: 3,
    status: 'OPEN',
    host: members.me,
    createdAt: '2026-11-24T13:55:00+09:00',
  },
  {
    id: 'r-106',
    title: '스타벅스 시즌 음료 같이 사요',
    cafe: '스타벅스 가천대역점',
    pickupPlace: 'AI공학관 1층 로비',
    deadlineAt: '2026-11-24T16:10:00+09:00',
    returnAt: '2026-11-24T16:45:00+09:00',
    maxQuantity: 6,
    orderedQuantity: 1,
    status: 'OPEN',
    host: members.coldFoam,
    createdAt: '2026-11-24T14:01:00+09:00',
  },
  {
    id: 'r-107',
    title: '이디야 다녀올게요, 열람실 배달',
    cafe: '이디야커피 가천대점',
    pickupPlace: 'AI공학관 5층 열람실 앞',
    deadlineAt: '2026-11-24T13:50:00+09:00',
    returnAt: '2026-11-24T14:30:00+09:00',
    maxQuantity: 8,
    orderedQuantity: 7,
    status: 'CLOSED',
    host: members.iceAll,
    createdAt: '2026-11-24T13:02:00+09:00',
  },
  {
    id: 'r-108',
    title: '3층 연구실 메가커피 공동구매',
    cafe: '메가MGC커피 가천대역점',
    pickupPlace: 'AI공학관 3층 복도 끝 소파',
    deadlineAt: '2026-11-24T13:30:00+09:00',
    returnAt: '2026-11-24T14:15:00+09:00',
    maxQuantity: 6,
    orderedQuantity: 6,
    status: 'PURCHASING',
    host: members.window3f,
    createdAt: '2026-11-24T12:48:00+09:00',
  },
  {
    id: 'r-103',
    title: '아침 컴포즈 같이 시켜요',
    cafe: '컴포즈커피 가천대점',
    pickupPlace: 'AI공학관 1층 로비',
    deadlineAt: '2026-11-24T09:20:00+09:00',
    returnAt: '2026-11-24T09:50:00+09:00',
    maxQuantity: 8,
    orderedQuantity: 5,
    status: 'CANCELLED',
    host: members.deadline,
    createdAt: '2026-11-24T08:40:00+09:00',
    notice: {
      body: '오늘 매장 오픈이 늦어진다고 해서 조금 기다려 볼게요.',
      updatedAt: '2026-11-24T09:24:00+09:00',
    },
    cancelReason: '매장이 설비 점검으로 임시 휴무라 구매할 수 없어요. 다음에 다시 모집할게요.',
    cancelledAt: '2026-11-24T09:31:00+09:00',
    viewerMemberId: 'u-me',
  },
  {
    id: 'r-104',
    title: '빽다방 아이스티 같이 사요',
    cafe: '빽다방 가천대점',
    pickupPlace: 'AI공학관 6층 엘리베이터 앞',
    deadlineAt: '2026-11-23T15:00:00+09:00',
    returnAt: '2026-11-23T15:30:00+09:00',
    maxQuantity: 6,
    orderedQuantity: 3,
    status: 'COMPLETED',
    host: members.me,
    createdAt: '2026-11-23T14:20:00+09:00',
    notice: {
      body: '아이스티 원액이 떨어져서 제 음료만 구매했어요. 참여해 주신 분들 요청 금액은 모두 0원이에요.',
      updatedAt: '2026-11-23T15:18:00+09:00',
    },
    confirmedAt: '2026-11-23T15:20:00+09:00',
    completedAt: '2026-11-23T15:21:00+09:00',
    completionType: 'NO_DRINKS',
    analysisUsage: 'NO_RECEIPT',
    viewerMemberId: 'u-02',
  },
  {
    id: 'r-109',
    title: '오후 3시 메가커피 한 번 더',
    cafe: '메가MGC커피 가천대역점',
    pickupPlace: 'AI공학관 1층 로비',
    deadlineAt: '2026-11-21T14:50:00+09:00',
    returnAt: '2026-11-21T15:20:00+09:00',
    maxQuantity: 10,
    orderedQuantity: 8,
    status: 'COMPLETED',
    host: members.caffeine,
    createdAt: '2026-11-21T14:10:00+09:00',
    completionType: 'PICKED_UP',
    analysisUsage: 'USED',
  },
  {
    id: 'r-113',
    title: '비 와서 스타벅스 대신 가드려요',
    cafe: '스타벅스 가천대역점',
    pickupPlace: 'AI공학관 1층 로비',
    deadlineAt: '2026-11-20T11:00:00+09:00',
    returnAt: '2026-11-20T11:40:00+09:00',
    maxQuantity: 5,
    orderedQuantity: 1,
    status: 'CANCELLED',
    host: members.me,
    createdAt: '2026-11-20T10:30:00+09:00',
    cancelReason: '다른 참여자가 없어 모집을 취소했어요.',
    cancelledAt: '2026-11-20T11:02:00+09:00',
  },
];

// ── 주문 (모집글별) ─────────────────────────────────
/**
 * 각 모집글의 카페 브랜드와 orderedQuantity에 맞춘 개별 주문 데이터
 */
export const ordersByRecruitment: Record<string, Order[]> = {
  // 메가MGC커피 (9 / 10잔)
  'r-101': [
    {
      member: members.caffeine,
      isHost: true,
      requestedAmount: null,
      items: [
        { id: 'o-1', menu: '아이스 아메리카노', option: '샷 추가', quantity: 1, actualQuantity: 1 },
      ],
    },
    {
      member: members.me,
      isHost: false,
      requestedAmount: 2000,
      items: [
        {
          id: 'o-2',
          menu: '아이스 바닐라라떼',
          option: '시럽 적게',
          quantity: 1,
          actualQuantity: 0,
          shortReason: '바닐라 시럽이 떨어져서 만들 수 없다고 했어요.',
        },
        { id: 'o-3', menu: '아이스 아메리카노', option: '기본', quantity: 1, actualQuantity: 1 },
      ],
    },
    {
      member: members.iceAll,
      isHost: false,
      requestedAmount: 4000,
      amountNeedsRecheck: true,
      items: [
        { id: 'o-4', menu: '아이스 아메리카노', option: '기본', quantity: 2, actualQuantity: 1 },
      ],
    },
    {
      member: members.decaf,
      isHost: false,
      requestedAmount: null,
      items: [
        { id: 'o-5', menu: '디카페인 아메리카노', option: '기본', quantity: 1, actualQuantity: null },
      ],
    },
    {
      member: members.window3f,
      isHost: false,
      requestedAmount: null,
      items: [
        { id: 'o-6', menu: '아이스 바닐라라떼', option: '시럽 적게', quantity: 1, actualQuantity: null },
        { id: 'o-7', menu: '딸기라떼', option: '기본', quantity: 1, actualQuantity: null },
      ],
    },
    {
      member: members.mintChoco,
      isHost: false,
      requestedAmount: 0,
      items: [
        {
          id: 'o-8',
          menu: '민트초코 프라페',
          option: '기본',
          quantity: 1,
          actualQuantity: 0,
          shortReason: '프라페 블렌더 점검 중이라 주문을 받지 않았어요.',
        },
      ],
    },
  ],

  // 컴포즈커피 (12 / 12잔)
  'r-102': [
    {
      member: members.deadline,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-21', menu: '아이스 아메리카노', option: '샷 추가', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.me,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-22', menu: '아이스 카페라떼', option: '얼음 적게', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.iceAll,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-23', menu: '리얼초코자바칩프라페', option: '기본', quantity: 3, actualQuantity: null }],
    },
    {
      member: members.window3f,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-24', menu: '바닐라라떼', option: '시럽 적게', quantity: 5, actualQuantity: null }],
    },
  ],

  // 투썸플레이스 (4 / 6잔)
  'r-110': [
    {
      member: members.lab502,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-110-1', menu: '아이스 아메리카노', option: '기본', quantity: 1, actualQuantity: null }],
    },
    {
      member: members.me,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-110-2', menu: '아이스 스페니쉬 연유 라떼', option: '얼음 적게', quantity: 1, actualQuantity: null }],
    },
    {
      member: members.decaf,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-110-3', menu: '디카페인 콜드브루', option: '기본', quantity: 2, actualQuantity: null }],
    },
  ],

  // 빽다방 (3 / 8잔)
  'r-105': [
    {
      member: members.me,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-105-1', menu: '원조커피(ICED)', option: '얼음 적게', quantity: 1, actualQuantity: null }],
    },
    {
      member: members.iceAll,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-105-2', menu: '앗!메리카노(ICED)', option: '샷 추가', quantity: 2, actualQuantity: null }],
    },
  ],

  // 스타벅스 (1 / 6잔)
  'r-106': [
    {
      member: members.coldFoam,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-106-1', menu: '아이스 카페 아메리카노', option: '샷 추가', quantity: 1, actualQuantity: null }],
    },
  ],

  // 이디야커피 (7 / 8잔)
  'r-107': [
    {
      member: members.iceAll,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-107-1', menu: '아이스 아메리카노', option: '기본', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.me,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-107-2', menu: '토피 넛 라떼', option: '시럽 적게', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.mintChoco,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-107-3', menu: '복숭아 아이스티', option: '얼음 없게', quantity: 3, actualQuantity: null }],
    },
  ],

  // 메가MGC커피 3층 연구실 (6 / 6잔)
  'r-108': [
    {
      member: members.window3f,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-108-1', menu: '큐브라떼', option: '기본', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.me,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-108-2', menu: '딸기쿠키프라페', option: '기본', quantity: 2, actualQuantity: null }],
    },
    {
      member: members.caffeine,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-108-3', menu: '할메가커피', option: '얼음 적게', quantity: 2, actualQuantity: null }],
    },
  ],

  // 취소된 모집 (r-103)
  'r-103': [
    {
      member: members.me,
      isHost: false,
      requestedAmount: null,
      items: [{ id: 'o-31', menu: '아이스 카페라떼', option: '기본', quantity: 1, actualQuantity: null }],
    },
  ],

  // 완료된 모집 (r-104)
  'r-104': [
    {
      member: members.me,
      isHost: true,
      requestedAmount: null,
      items: [{ id: 'o-41', menu: '아이스 아메리카노', option: '기본', quantity: 1, actualQuantity: 1 }],
    },
    {
      member: members.iceAll,
      isHost: false,
      requestedAmount: 0,
      items: [
        {
          id: 'o-42',
          menu: '아이스티',
          option: '복숭아, 샷 추가',
          quantity: 1,
          actualQuantity: 0,
          shortReason: '아이스티 원액이 떨어져 구매하지 못했어요.',
        },
      ],
    },
    {
      member: members.decaf,
      isHost: false,
      requestedAmount: 0,
      items: [
        {
          id: 'o-43',
          menu: '아이스티',
          option: '레몬',
          quantity: 1,
          actualQuantity: 0,
          shortReason: '아이스티 원액이 떨어져 구매하지 못했어요.',
        },
      ],
    },
  ],
};

/** 주문 입력 시트의 기존 주문 예시 (참여자로 수정할 때) */
export const draftOrderExample = [
  { menu: '아이스 바닐라라떼', option: '시럽 적게', quantity: 1 },
  { menu: '아이스 아메리카노', option: '기본', quantity: 1 },
];

/** 주문 입력 시트의 메뉴 입력 예시 문구 */
export const menuPlaceholders = {
  menu: '예: 아이스 아메리카노',
  option: '예: 샷 추가, 얼음 적게',
};

// ── 영수증 분석 (r-101) ─────────────────────────────
export const receiptAnalysis: ReceiptAnalysis = {
  state: 'DONE',
  callsUsed: 1,
  callLimit: 2,
  analyzedAt: '2026-11-24T14:34:00+09:00',
  lines: [
    {
      id: 'x-1',
      rawName: '(ICE)아메리카노',
      quantity: 2,
      matchedKey: '아이스 아메리카노|기본',
      result: 'MISMATCH',
      detail: '주문 3잔, 영수증 2잔',
    },
    {
      id: 'x-2',
      rawName: '(ICE)아메리카노 샷추가',
      quantity: 1,
      matchedKey: '아이스 아메리카노|샷 추가',
      result: 'MATCH',
    },
    {
      id: 'x-3',
      rawName: '(ICE)바닐라라떼',
      quantity: 1,
      matchedKey: '아이스 바닐라라떼|시럽 적게',
      result: 'MISMATCH',
      detail: '주문 2잔, 영수증 1잔',
    },
    {
      id: 'x-4',
      rawName: '디카페인아메리카노(HOT)',
      quantity: 1,
      matchedKey: '디카페인 아메리카노|따뜻하게',
      result: 'MATCH',
    },
    {
      id: 'x-5',
      rawName: '콜드브루',
      quantity: 1,
      matchedKey: null,
      result: 'MISMATCH',
      detail: '사전 주문에 없는 품목',
    },
    {
      id: 'x-6',
      rawName: '딸■라■',
      quantity: 1,
      matchedKey: null,
      result: 'UNKNOWN',
      detail: '글자 일부를 읽지 못했어요',
    },
    {
      id: 'x-7',
      rawName: '■■ 아메■■■',
      quantity: null,
      matchedKey: null,
      result: 'UNKNOWN',
      detail: '품목명과 수량을 읽지 못했어요',
    },
    {
      id: 'x-8',
      rawName: '영수증에 없음',
      quantity: 0,
      matchedKey: '민트초코 프라페|휘핑 없이',
      result: 'MISMATCH',
      detail: '주문 1잔, 영수증 0잔',
    },
  ],
};

/** 영수증 그림(크롭 화면용 정적 예시) */
export const receiptPaper = {
  store: '메가MGC커피 가천대역점',
  meta: ['사업자 120-**-*****', 'TEL 031-***-****', '2026-11-24 14:31'],
  items: [
    { name: '(ICE)아메리카노', qty: 2, price: '4,000' },
    { name: '(ICE)아메리카노 샷추가', qty: 1, price: '2,500' },
    { name: '(ICE)바닐라라떼', qty: 1, price: '3,400' },
    { name: '디카페인아메리카노(HOT)', qty: 1, price: '2,500' },
    { name: '콜드브루', qty: 1, price: '3,500' },
    { name: '딸■라■', qty: 1, price: '3,900' },
    { name: '■■ 아메■■■', qty: null, price: '2,000' },
  ],
  payment: ['합계 21,800', '카드 **** **** **** 4821', '승인번호 3048****'],
};

/** AI 불일치 설명 시 재사용할 수 있는 기존 구매 변경 사유 (구매 관리 입력값에서 채워짐) */
export const groupExplanationExample = '영수증 아랫부분이 접혀서 인쇄가 흐려요.';

// ── 내 활동 ────────────────────────────────────────
export const myActivity: ActivityEntry[] = [
  { recruitmentId: 'r-101', relation: 'JOINED', myQuantity: 2 },
  { recruitmentId: 'r-107', relation: 'JOINED', myQuantity: 1 },
  { recruitmentId: 'r-109', relation: 'JOINED', myQuantity: 1 },
  { recruitmentId: 'r-103', relation: 'JOINED', myQuantity: 1 },
  { recruitmentId: 'r-105', relation: 'HOSTED', myQuantity: 1 },
  { recruitmentId: 'r-104', relation: 'HOSTED', myQuantity: 1 },
  { recruitmentId: 'r-113', relation: 'HOSTED', myQuantity: 1 },
];

// ── 인증 화면 오류 예시 ─────────────────────────────
export const authExamples = {
  takenEmails: ['jiwoo@example.com', 'dawn.coding@example.com'],
  takenNicknames: ['커피수혈러', '새벽코딩', '얼죽아'],
  /** 로그인 성공 예시 계정 (프로토타입 전용, 실제 인증 없음) */
  demoLogin: { email: 'dawn.coding@example.com', password: 'miri1234' },
};

// ── 모집 작성 화면 ─────────────────────────────────
/** 참여자가 있는 상태에서 수정할 때의 예시 (r-101 기준) */
export const editExample = {
  recruitmentId: 'r-101',
  otherParticipantCount: 5,
};

export const newRecruitmentDefaults = {
  title: '',
  cafe: '',
  pickupPlace: '',
  deadline: '15:00',
  returnTime: '15:30',
  maxQuantity: 8,
};
