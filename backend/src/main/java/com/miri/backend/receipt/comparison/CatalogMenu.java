package com.miri.backend.receipt.comparison;

import java.util.List;
import java.util.Objects;

/**
 * 비교 시점의 카탈로그 메뉴(카페·메뉴 정책 4~5장). 판매 중단 메뉴·옵션도 포함해 넘긴다. 판매 중단 항목은 후보의 여지를
 * 넓히는 데만 쓰고 추가({@code EXTRA}) 조합으로 확정하지 않는다.
 *
 * @param menuId 메뉴 ID
 * @param cafeId 메뉴가 속한 카페(카테고리의 카페). 모집의 카페와 다르면 후보에서 제외한다
 * @param name 현재 메뉴명
 * @param active 메뉴와 카테고리가 모두 판매 중인지
 * @param groups 메뉴의 옵션 그룹
 */
public record CatalogMenu(long menuId, long cafeId, String name, boolean active, List<CatalogGroup> groups) {

	public CatalogMenu {
		Objects.requireNonNull(name, "name");
		groups = List.copyOf(groups);
	}

	/** 옵션 그룹. {@code minSelect ≥ 1}이면 필수, {@code maxSelect = 1}이면 단일 선택이다. */
	public record CatalogGroup(long groupId, String name, int minSelect, int maxSelect, List<CatalogOption> options) {

		public CatalogGroup {
			Objects.requireNonNull(name, "name");
			options = List.copyOf(options);
			if (minSelect < 0 || maxSelect < 1 || minSelect > maxSelect) {
				throw new IllegalArgumentException("Invalid option group selection range");
			}
		}

	}

	public record CatalogOption(long optionId, String name, boolean active) {

		public CatalogOption {
			Objects.requireNonNull(name, "name");
		}

	}

}
