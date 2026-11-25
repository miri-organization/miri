/**
 * 표시용 계산 도우미 (프로토타입 화면 표현 전용)
 * 정원·마감·확정 정책 검증은 이후 기능 단계에서 별도 모듈로 구현한다.
 */
import { DEMO_NOW } from '../mock/sampleData';
import type { MenuSummary, Order, OrderItem, PurchaseResult } from './types';

const KST_OFFSET_MIN = 9 * 60;

function kst(iso: string) {
  const d = new Date(iso);
  return new Date(d.getTime() + KST_OFFSET_MIN * 60_000);
}

/** 14:20 */
export function hm(iso: string) {
  const d = kst(iso);
  return `${String(d.getUTCHours()).padStart(2, '0')}:${String(d.getUTCMinutes()).padStart(2, '0')}`;
}

/** 11월 24일 */
export function md(iso: string) {
  const d = kst(iso);
  return `${d.getUTCMonth() + 1}월 ${d.getUTCDate()}일`;
}

export function isToday(iso: string) {
  return md(iso) === md(DEMO_NOW);
}

/** 오늘이면 시각만, 아니면 날짜와 시각 */
export function whenLabel(iso: string) {
  return isToday(iso) ? hm(iso) : `${md(iso)} ${hm(iso)}`;
}

export function minutesUntil(iso: string) {
  return Math.round((new Date(iso).getTime() - new Date(DEMO_NOW).getTime()) / 60_000);
}

export function remainLabel(iso: string) {
  const min = minutesUntil(iso);
  if (min <= 0) return '마감됨';
  if (min < 60) return `${min}분 남음`;
  const h = Math.floor(min / 60);
  const r = min % 60;
  return r ? `${h}시간 ${r}분 남음` : `${h}시간 남음`;
}

/** 마감 임박 기준: 15분 이하 */
export const SOON_MINUTES = 15;

export function won(n: number) {
  return `${n.toLocaleString('ko-KR')}원`;
}

export function resultOf(item: Pick<OrderItem, 'quantity' | 'actualQuantity'>): PurchaseResult {
  if (item.actualQuantity === null) return 'UNCONFIRMED';
  if (item.actualQuantity === 0) return 'NONE';
  if (item.actualQuantity < item.quantity) return 'PARTIAL';
  return 'FULL';
}

export const menuKey = (menu: string, option: string) => `${menu}|${option}`;

export function summarizeByMenu(orders: Order[]): MenuSummary[] {
  const map = new Map<string, MenuSummary>();
  for (const order of orders) {
    for (const item of order.items) {
      const key = menuKey(item.menu, item.option);
      const row = map.get(key) ?? { key, menu: item.menu, option: item.option, quantity: 0, members: [] };
      row.quantity += item.quantity;
      row.members.push(order.member.nickname);
      map.set(key, row);
    }
  }
  return [...map.values()].sort((a, b) => b.quantity - a.quantity);
}

export function cupsOf(order: Order) {
  return order.items.reduce((sum, i) => sum + i.quantity, 0);
}
