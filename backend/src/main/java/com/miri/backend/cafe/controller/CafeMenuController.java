package com.miri.backend.cafe.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.cafe.dto.CafeListResponse;
import com.miri.backend.cafe.dto.CafeMenusResponse;
import com.miri.backend.cafe.dto.MenuDetailResponse;
import com.miri.backend.cafe.service.CafeMenuQueryService;

import lombok.RequiredArgsConstructor;

@RestController
@RequiredArgsConstructor
public class CafeMenuController {

	private final CafeMenuQueryService cafeMenuQueryService;

	@GetMapping("/api/cafes")
	public CafeListResponse getCafes() {
		return cafeMenuQueryService.getCafes();
	}

	@GetMapping("/api/cafes/{cafeId}/menus")
	public CafeMenusResponse getMenusOfCafe(@PathVariable Long cafeId) {
		return cafeMenuQueryService.getMenusOfCafe(cafeId);
	}

	@GetMapping("/api/menus/{menuId}")
	public MenuDetailResponse getMenu(@PathVariable Long menuId) {
		return cafeMenuQueryService.getMenu(menuId);
	}

}
