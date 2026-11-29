package com.miri.backend.cafe.dto;

import java.util.List;

import org.jspecify.annotations.Nullable;

import com.miri.backend.cafe.domain.Cafe;

import io.swagger.v3.oas.annotations.media.Schema;

public record CafeListResponse(List<Item> items) {

	public static CafeListResponse from(List<Cafe> cafes) {
		return new CafeListResponse(cafes.stream().map(Item::from).toList());
	}

	@Schema(name = "CafeListResponseItem")
	public record Item(Long cafeId, String name, @Nullable String address) {

		static Item from(Cafe cafe) {
			return new Item(cafe.getId(), cafe.getName(), cafe.getAddress());
		}

	}

}
