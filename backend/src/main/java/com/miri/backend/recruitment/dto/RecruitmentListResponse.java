package com.miri.backend.recruitment.dto;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Slice;

import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 전체 개수 없이 다음 페이지 여부만 준다. 게시판은 "더 보기" 방식으로 충분하고 COUNT 쿼리가 필요 없다.
 */
public record RecruitmentListResponse(List<Item> items, int page, int size, boolean hasNext) {

	public static RecruitmentListResponse of(Slice<Recruitment> slice, Instant now) {
		List<Item> items = slice.getContent().stream().map(recruitment -> Item.of(recruitment, now)).toList();
		return new RecruitmentListResponse(items, slice.getNumber(), slice.getSize(), slice.hasNext());
	}

	@Schema(name = "RecruitmentListResponseItem")
	public record Item(
			Long recruitmentId,
			String title,
			CafeSummary cafe,
			String pickupPlace,
			Instant deadlineAt,
			Instant expectedReturnAt,
			int maxQuantity,
			int orderedQuantity,
			int remainingQuantity,
			RecruitmentStatus status,
			String hostNickname) {

		static Item of(Recruitment recruitment, Instant now) {
			return new Item(recruitment.getId(), recruitment.getTitle(), CafeSummary.from(recruitment.getCafe()),
					recruitment.getPickupPlace(), recruitment.getDeadlineAt(), recruitment.getExpectedReturnAt(),
					recruitment.getMaxQuantity(), recruitment.getOrderedQuantity(),
					recruitment.getMaxQuantity() - recruitment.getOrderedQuantity(), recruitment.statusAt(now),
					recruitment.getHost().getNickname());
		}

	}

}
