/**
 * 표시용 계산 도우미. `won`은 실제 화면에서도 쓰고, 나머지는 샘플 주문 모양(Order)을 쓰는
 * 프로토타입(구매 관리·영수증) 전용이다. 시간 표시는 실제 시각 기준의 time.ts를 쓴다.
 */
import type { MenuSummary, Order, OrderItem, PurchaseResult } from './types';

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
