package com.miri.backend.cafe.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.cafe.dto.CafeListResponse;
import com.miri.backend.cafe.dto.CafeMenusResponse;
import com.miri.backend.cafe.dto.MenuDetailResponse;
import com.miri.backend.cafe.repository.CafeRepository;
import com.miri.backend.cafe.repository.MenuOptionRepository;
import com.miri.backend.cafe.repository.MenuRepository;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import lombok.RequiredArgsConstructor;

/**
 * 카페·메뉴 카탈로그 조회. 비활성 행과 비활성 상위에 속한 행은 조회하지 않는다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class CafeMenuQueryService {

	private final CafeRepository cafeRepository;

	private final MenuRepository menuRepository;

	private final MenuOptionRepository menuOptionRepository;

	public CafeListResponse getCafes() {
		return CafeListResponse.from(cafeRepository.findByActiveTrueOrderByDisplayOrderAscIdAsc());
	}

	public CafeMenusResponse getMenusOfCafe(Long cafeId) {
		Cafe cafe = cafeRepository.findByIdAndActiveTrue(cafeId)
				.orElseThrow(() -> new BusinessException(ErrorCode.CAFE_NOT_FOUND));
		return CafeMenusResponse.of(cafe, menuRepository.findActiveMenusOfCafe(cafeId));
	}

	public MenuDetailResponse getMenu(Long menuId) {
		Menu menu = menuRepository.findActiveMenu(menuId)
				.orElseThrow(() -> new BusinessException(ErrorCode.MENU_NOT_FOUND));
		return MenuDetailResponse.of(menu, menuOptionRepository.findActiveOptionsOfMenu(menuId));
	}

}
