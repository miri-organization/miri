/**
 * 실제 시각 기준의 시간 계산과 표시(서버 연동 화면 전용).
 *
 * - 화면 시간대는 Asia/Seoul이다. 서울은 1988년 이후 일광 절약 시간이 없어 UTC+9 고정 오프셋으로 계산한다.
 *   브라우저의 시간대 설정과 무관하게 같은 값을 보여 준다.
 * - 서버는 UTC(`...Z`)로 응답하고, 요청은 오프셋이 있는 ISO-8601(`+09:00`)로 보낸다.
 * - 마감·복귀 입력은 시각(HH:MM)만 받고 날짜는 기준 시각 이후의 가장 가까운 시점으로 정한다.
 *   마감은 "현재 < 마감 ≤ 현재+24h", 복귀는 "마감 < 복귀 ≤ 마감+24h"이므로 이 방식으로 모든 유효한 값을
 *   하나씩 고를 수 있고, 자정을 넘는 값(23:45 → 다음 날 00:10)도 날짜를 잃지 않는다.
 *
 * Mock 화면은 기존 `format.ts`(고정 데모 시각)를 계속 쓴다.
 */

import type { RecruitmentStatus } from './types';

export const SEOUL_TIME_ZONE = 'Asia/Seoul';
const SEOUL_OFFSET_MS = 9 * 60 * 60_000;
const MINUTE_MS = 60_000;
const DAY_MS = 24 * 60 * MINUTE_MS;

/** 서울 벽시계 기준의 연·월·일·시·분 */
function seoul(at: Date | string) {
  const d = new Date(new Date(at).getTime() + SEOUL_OFFSET_MS);
  return {
    year: d.getUTCFullYear(),
    month: d.getUTCMonth() + 1,
    day: d.getUTCDate(),
    hour: d.getUTCHours(),
    minute: d.getUTCMinutes(),
  };
}

const pad = (n: number) => String(n).padStart(2, '0');

/** 14:20 */
export function hmSeoul(at: Date | string) {
  const t = seoul(at);
  return `${pad(t.hour)}:${pad(t.minute)}`;
}

/** 서울 날짜의 일 번호(날짜 비교용) */
function seoulDayNumber(at: Date | string) {
  return Math.floor((new Date(at).getTime() + SEOUL_OFFSET_MS) / DAY_MS);
}

/** 오늘·내일·12월 4일 */
export function dayLabel(at: Date | string, now: Date) {
  const diff = seoulDayNumber(at) - seoulDayNumber(now);
  if (diff === 0) return '오늘';
  if (diff === 1) return '내일';
  if (diff === -1) return '어제';
  const t = seoul(at);
  return `${t.month}월 ${t.day}일`;
}

/** 오늘이면 시각만, 아니면 날짜와 시각: "14:20", "내일 00:10", "12월 4일 09:00" */
export function whenSeoul(at: Date | string, now: Date) {
  const day = dayLabel(at, now);
  return day === '오늘' ? hmSeoul(at) : `${day} ${hmSeoul(at)}`;
}

/** 서버 요청용 ISO-8601(초 0, 서울 오프셋): 2026-12-03T23:50:00+09:00 */
export function toSeoulIso(at: Date) {
  const t = seoul(at);
  return `${t.year}-${pad(t.month)}-${pad(t.day)}T${pad(t.hour)}:${pad(t.minute)}:00+09:00`;
}

/** "HH:MM" 형식인지 */
export function isHm(value: string) {
  return /^([01]\d|2[0-3]):[0-5]\d$/.test(value);
}

/** 서울 시각 HH:MM이 `after`보다 뒤인 가장 가까운 시점 */
export function nextOccurrence(hm: string, after: Date): Date {
  const [hour, minute] = hm.split(':').map(Number);
  const base = seoul(after);
  // 기준 날짜(서울)의 HH:MM을 UTC로 바꾼 값
  let candidate = Date.UTC(base.year, base.month - 1, base.day, hour, minute) - SEOUL_OFFSET_MS;
  if (candidate <= after.getTime()) candidate += DAY_MS;
  return new Date(candidate);
}

/** 작성 기본값: 마감은 현재+20분을 10분 단위로 올림, 복귀는 마감+30분 */
export function defaultTimes(now: Date) {
  const step = 10 * MINUTE_MS;
  const deadline = new Date(Math.ceil((now.getTime() + 20 * MINUTE_MS) / step) * step);
  const expectedReturn = new Date(deadline.getTime() + 30 * MINUTE_MS);
  return { deadline, expectedReturn };
}

export function addHours(at: Date | string, hours: number) {
  return new Date(new Date(at).getTime() + hours * 60 * MINUTE_MS);
}

/** 남은 분(올림). 지났으면 0 이하 */
export function minutesLeft(at: Date | string, now: Date) {
  return Math.ceil((new Date(at).getTime() - now.getTime()) / MINUTE_MS);
}

/** 마감 시각이 지났지만 마지막 서버 응답은 OPEN이다. */
export function needsDeadlineCheck(r: { status: RecruitmentStatus; deadlineAt: string }, now: Date) {
  return r.status === 'OPEN' && Date.parse(r.deadlineAt) <= now.getTime();
}

export function remainText(at: Date | string, now: Date) {
  const min = minutesLeft(at, now);
  if (min <= 0) return '마감됨';
  if (min < 60) return `${min}분 남음`;
  const h = Math.floor(min / 60);
  const r = min % 60;
  return r ? `${h}시간 ${r}분 남음` : `${h}시간 남음`;
}

/** 남은 시간 강조(PR #8 디자인): 10분 이하 urgent, 20분 이하 warn */
export function urgencyOf(at: Date | string, now: Date): 'urgent' | 'warn' | null {
  const min = minutesLeft(at, now);
  if (min <= 0) return null;
  if (min <= 10) return 'urgent';
  if (min <= 20) return 'warn';
  return null;
}

/** 마감 임박 배지 기준: 15분 이하(기존 디자인) */
export const SOON_MINUTES = 15;
