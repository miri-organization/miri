package com.miri.backend.cafe.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import com.miri.backend.cafe.dto.CafeListResponse;
import com.miri.backend.cafe.dto.CafeMenusResponse;
import com.miri.backend.cafe.dto.MenuDetailResponse;
import com.miri.backend.cafe.service.CafeMenuQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "카페·메뉴")
@RestController
@RequiredArgsConstructor
public class CafeMenuController {

	private final CafeMenuQueryService cafeMenuQueryService;

	@Operation(summary = "카페 지점 목록", description = "비로그인 가능. 판매 중인 카페 지점을 표시 순서로 준다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@GetMapping("/api/cafes")
	public CafeListResponse getCafes() {
		return cafeMenuQueryService.getCafes();
	}

	@Operation(summary = "지점 메뉴 목록", description = "비로그인 가능. 지점의 판매 중인 카테고리와 메뉴를 준다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`CAFE_NOT_FOUND` 없거나 판매 중단된 카페")
	@GetMapping("/api/cafes/{cafeId}/menus")
	public CafeMenusResponse getMenusOfCafe(@PathVariable Long cafeId) {
		return cafeMenuQueryService.getMenusOfCafe(cafeId);
	}

	@Operation(summary = "메뉴 상세", description = "비로그인 가능. 메뉴와 선택할 수 있는 옵션 그룹(최소·최대 선택 수)을 준다.")
	@ApiResponse(responseCode = "200", description = "성공")
	@ApiResponse(responseCode = "404", description = "`MENU_NOT_FOUND` 없거나 판매 중단된 메뉴")
	@GetMapping("/api/menus/{menuId}")
	public MenuDetailResponse getMenu(@PathVariable Long menuId) {
		return cafeMenuQueryService.getMenu(menuId);
	}

}
