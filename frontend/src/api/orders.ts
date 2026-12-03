import { ApiError, apiRequest } from './client';
import type { MyPurchase } from './purchase';

export interface OrderLineRequest {
  menuId: number;
  optionIds: number[];
  quantity: number;
}

interface OrderOptionName {
  optionId: number;
  groupName: string;
  optionName: string;
}

export interface OrderItem {
  orderItemId: number;
  menuId: number;
  menuName: string;
  basePrice: number;
  options: (OrderOptionName & { extraPrice: number })[];
  unitPrice: number;
  quantity: number;
  lineAmount: number;
}

export interface OrderContents {
  items: OrderItem[];
  totalQuantity: number;
  expectedAmount: number;
}

export interface MyOrder extends OrderContents {
  recruitmentId: number;
  /** 본인의 구매 결과와 요청 금액. 구매 확정 이후에만 값이 있다(구매 정책 8.3) */
  purchase: MyPurchase | null;
}

export interface HostOrders {
  recruitmentId: number;
  participants: (OrderContents & { nickname: string; host: boolean })[];
  menuTotals: { menuId: number; menuName: string; options: OrderOptionName[]; totalQuantity: number; expectedAmount: number }[];
  totalQuantity: number;
  expectedAmount: number;
}

const myOrderPath = (id: number) => `/recruitments/${id}/participations/me`;

export async function fetchMyOrder(id: number, signal?: AbortSignal): Promise<MyOrder | null> {
  try {
    return await apiRequest<MyOrder>(myOrderPath(id), { signal });
  } catch (error) {
    if (error instanceof ApiError && error.status === 404 && error.code === 'PARTICIPATION_NOT_FOUND') return null;
    throw error;
  }
}

export function replaceMyOrder(id: number, items: OrderLineRequest[]) {
  return apiRequest<MyOrder>(myOrderPath(id), { method: 'PUT', json: { items } });
}

export function withdrawMyOrder(id: number) {
  return apiRequest<void>(myOrderPath(id), { method: 'DELETE' });
}

export function fetchHostOrders(id: number, signal?: AbortSignal) {
  return apiRequest<HostOrders>(`/recruitments/${id}/orders`, { signal });
}
