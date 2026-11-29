package com.miri.backend.activity.dto;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.Slice;

import com.miri.backend.activity.domain.ActivityBucket;
import com.miri.backend.activity.domain.ActivityRelation;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.dto.CafeSummary;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 내 활동(공지·내 활동 정책 4.4). 다른 참여자의 주문·구매 결과·금액, 회원 ID, 이메일은 넣지 않는다.
 * 전체 개수 대신 다음 페이지 여부만 주고, 탭별 개수는 선택한 relation 전체 기준이다.
 */
public record MyActivityResponse(String relation, String bucket, List<Item> items, Counts counts, int page, int size,
		boolean hasNext) {

	/**
	 * @param myQuantities 모집 ID별 내 주문 수량. 없으면 0이다(K2)
	 * @param nothingToDeliver 확정·완료 모집 ID별 "전달할 음료 없음". 그 밖의 모집은 null로 응답한다
	 */
	public static MyActivityResponse of(ActivityRelation relation, ActivityBucket bucket, Slice<Recruitment> slice,
			Counts counts, Map<Long, Integer> myQuantities, Map<Long, Boolean> nothingToDeliver, Instant now) {
		List<Item> items = slice.getContent().stream()
				.map(recruitment -> Item.of(recruitment, myQuantities.getOrDefault(recruitment.getId(), 0),
						nothingToDeliver.get(recruitment.getId()), now))
				.toList();
		return new MyActivityResponse(relation.getValue(), bucket.getValue(), items, counts, slice.getNumber(),
				slice.getSize(), slice.hasNext());
	}

	@Schema(name = "MyActivityResponseItem")
	public record Item(Long recruitmentId, String title, CafeSummary cafe, String pickupPlace, Instant deadlineAt,
			Instant expectedReturnAt, int maxQuantity, int orderedQuantity, int remainingQuantity,
			RecruitmentStatus status, String hostNickname, int myQuantity, @Nullable Boolean nothingToDeliver) {

		static Item of(Recruitment recruitment, int myQuantity, @Nullable Boolean nothingToDeliver, Instant now) {
			return new Item(recruitment.getId(), recruitment.getTitle(),
					new CafeSummary(recruitment.getCafe().getId(), recruitment.getCafe().getName(),
							recruitment.getCafe().isActive()),
					recruitment.getPickupPlace(), recruitment.getDeadlineAt(), recruitment.getExpectedReturnAt(),
					recruitment.getMaxQuantity(), recruitment.getOrderedQuantity(),
					recruitment.getMaxQuantity() - recruitment.getOrderedQuantity(), recruitment.statusAt(now),
					recruitment.getHost().getNickname(), myQuantity, nothingToDeliver);
		}

	}

	public record Counts(long ongoing, long done, long cancelled) {

		/** 저장 상태별 개수를 진행 구분으로 합친다. */
		public static Counts of(Map<RecruitmentStatus, Long> byStatus) {
			long[] totals = new long[ActivityBucket.values().length];
			byStatus.forEach((status, count) -> totals[ActivityBucket.of(status).ordinal()] += count);
			return new Counts(totals[ActivityBucket.ONGOING.ordinal()], totals[ActivityBucket.DONE.ordinal()],
					totals[ActivityBucket.CANCELLED.ordinal()]);
		}

	}

}
