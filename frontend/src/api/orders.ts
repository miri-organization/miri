import { ApiError, apiRequest } from './client';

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
