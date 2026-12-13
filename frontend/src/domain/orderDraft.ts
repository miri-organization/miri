import type { MenuDetail } from '../api/cafes';
import type { OrderItem, OrderLineRequest } from '../api/orders';

export interface OrderDraftLine {
  key: number;
  menuId: number | null;
  menuName: string;
  optionIds: number[];
  quantity: number;
  menu: MenuDetail | null;
  applyDefaults: boolean;
}

export function orderKey(menuId: number, optionIds: readonly number[]) {
  return `${menuId}:${[...new Set(optionIds)].sort((a, b) => a - b).join(',')}`;
}

export function orderItemKey(item: OrderItem) {
  return orderKey(item.menuId, item.options.map((option) => option.optionId));
}

export function checkOptions(menu: MenuDetail | null, optionIds: readonly number[]) {
  if (!menu) return { issue: '현재 메뉴와 옵션을 확인해 주세요.', price: null };
  const selected = new Set(optionIds);
  let matched = 0;
  let price = menu.basePrice;
  for (const group of menu.optionGroups) {
    const options = group.options.filter((option) => selected.has(option.optionId));
    if (options.length < group.minSelect) return { issue: `${group.name} 옵션을 ${group.minSelect}개 이상 골라 주세요.`, price: null };
    if (options.length > group.maxSelect) return { issue: `${group.name} 옵션은 ${group.maxSelect}개까지 고를 수 있습니다.`, price: null };
    matched += options.length;
    price += options.reduce((sum, option) => sum + option.extraPrice, 0);
  }
  if (matched !== selected.size) return { issue: '현재 판매 중인 옵션으로 바꿔 주세요.', price: null };
  return { issue: null, price };
}

/** 조합별 합산 뒤 증가 여부를 판단해야 여러 줄로 나눠도 기존 수량 한도가 적용된다. */
export function evaluateOrder(lines: OrderDraftLine[], original: readonly OrderItem[], cafeActive: boolean) {
  const snapshots = new Map(original.map((item) => [orderItemKey(item), item]));
  const groups = new Map<string, { request: OrderLineRequest; menu: MenuDetail | null; keys: number[] }>();
  const evaluations = new Map<number, { issue: string | null; unitPrice: number | null; increaseLimit: number }>();
  let quantity = 0;
  for (const line of lines) {
    quantity += line.quantity;
    if (line.menuId === null) {
      evaluations.set(line.key, { issue: '목록에서 메뉴를 골라 주세요.', unitPrice: null, increaseLimit: 0 });
      continue;
    }
    const key = orderKey(line.menuId, line.optionIds);
    const group = groups.get(key);
    if (group) {
      group.request.quantity += line.quantity;
      group.menu ??= line.menu;
      group.keys.push(line.key);
    } else {
      const optionIds = [...new Set(line.optionIds)].sort((a, b) => a - b);
      groups.set(key, { request: { menuId: line.menuId, optionIds, quantity: line.quantity }, menu: line.menu, keys: [line.key] });
    }
  }

  let amount = 0;
  let hasDuplicates = false;
  for (const [key, group] of groups) {
    const saved = snapshots.get(key);
    const current = checkOptions(group.menu, group.request.optionIds);
    const unitPrice = saved?.unitPrice ?? current.price;
    const growthIssue = !cafeActive ? '카페의 판매가 중단되어 주문을 추가하거나 늘릴 수 없습니다.'
      : current.issue ?? (!saved && unitPrice !== null && unitPrice > 2_147_483_647 ? '이 조합의 가격이 주문 범위를 넘습니다.' : null);
    const savedQuantity = saved?.quantity ?? 0;
    const issue = group.request.quantity > savedQuantity ? growthIssue : null;
    const increaseLimit = growthIssue ? Math.max(0, savedQuantity - group.request.quantity) : 30;
    for (const lineKey of group.keys) evaluations.set(lineKey, { issue, unitPrice, increaseLimit });
    if (unitPrice !== null) amount += unitPrice * group.request.quantity;
    if (group.keys.length > 1) hasDuplicates = true;
  }

  const valid = [...evaluations.values()].every((line) => !line.issue);
  return { lines: evaluations, quantity, amount, hasDuplicates, valid, items: [...groups.values()].map((group) => group.request) };
}
