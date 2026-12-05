/** 카페·메뉴 카탈로그 조회(공개). 계약은 docs/policies/cafe-menu-policy.md */
import { apiRequest } from './client';

export interface CafeItem {
  cafeId: number;
  name: string;
  /** 주소가 없는 지점은 null */
  address: string | null;
}

export interface CafeMenuSummary {
  menuId: number;
  name: string;
  basePrice: number;
}

export interface CafeMenuCategory {
  categoryId: number;
  name: string;
  menus: CafeMenuSummary[];
}

export interface CafeMenus {
  cafeId: number;
  cafeName: string;
  categories: CafeMenuCategory[];
}

export interface MenuOption {
  optionId: number;
  name: string;
  extraPrice: number;
  isDefault: boolean;
}

export interface MenuOptionGroup {
  groupId: number;
  name: string;
  minSelect: number;
  maxSelect: number;
  options: MenuOption[];
}

export interface MenuDetail {
  menuId: number;
  cafeId: number;
  categoryId: number;
  name: string;
  basePrice: number;
  optionGroups: MenuOptionGroup[];
}

/** 판매 중인 지점 목록 */
export async function fetchCafes(signal?: AbortSignal): Promise<CafeItem[]> {
  const res = await apiRequest<{ items: CafeItem[] }>('/cafes', { signal });
  return res.items;
}

/** 지점의 판매 중인 메뉴(카테고리별). 없거나 판매 중단이면 404 CAFE_NOT_FOUND. 주문 화면(F-4)에서 사용 */
export function fetchCafeMenus(cafeId: number, signal?: AbortSignal) {
  return apiRequest<CafeMenus>(`/cafes/${cafeId}/menus`, { signal });
}

/** 메뉴와 옵션 그룹. 판매 중단이면 404 MENU_NOT_FOUND. 주문 화면(F-4)에서 사용 */
export function fetchMenu(menuId: number, signal?: AbortSignal) {
  return apiRequest<MenuDetail>(`/menus/${menuId}`, { signal });
}
