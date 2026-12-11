package com.miri.backend.participation.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.domain.PurchaseResult;
import com.miri.backend.recruitment.domain.AnalysisUsage;
import com.miri.backend.recruitment.domain.Recruitment;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 내 주문. 금액은 등록된 가격으로 계산한 예상 금액이며 최종 요청 금액(M8)과 다르다.
 * {@code purchase}는 구매 확정 이후에만 값이 있는 본인의 구매 결과와 요청 금액이다(구매 정책 8.3, 권한표 5장).
 */
public record MyOrderResponse(Long recruitmentId, List<Item> items, int totalQuantity, long expectedAmount,
		@Nullable MyPurchase purchase) {

	/** 주문 저장 응답. 저장은 OPEN에서만 성공하므로 구매 결과가 없다. */
	public static MyOrderResponse of(Long recruitmentId, Participation participation) {
		return of(recruitmentId, participation, null);
	}

	/** 조회 응답. 확정 전과 취소된 모집은 구매 결과를 공개하지 않는다. */
	public static MyOrderResponse of(Recruitment recruitment, Participation participation) {
		boolean host = recruitment.isHostedBy(participation.getMember().getId());
		MyPurchase purchase = recruitment.isPurchaseConfirmed()
				? MyPurchase.of(participation, host, recruitment.getAnalysisUsage()) : null;
		return of(recruitment.getId(), participation, purchase);
	}

	private static MyOrderResponse of(Long recruitmentId, Participation participation, @Nullable MyPurchase purchase) {
		List<Item> items = participation.getItems().stream().map(Item::from).toList();
		return new MyOrderResponse(recruitmentId, items, participation.totalQuantity(), participation.expectedAmount(),
				purchase);
	}

	/**
	 * 담당자 본인의 금액은 항상 null이다(PAY-10). 품목은 주문 품목과 같은 순서다. {@code analysisUsage}는 구매 확정 당시 영수증
	 * 분석 활용 여부이며 참여자에게 공개하는 분석 정보는 이것뿐이다(OCR-14, 권한표 5장). 확정 요약이 없던 이전 데이터는 null이다.
	 */
	public record MyPurchase(List<ItemResult> items, int totalActualQuantity, @Nullable Integer requestedAmount,
			@Nullable AnalysisUsage analysisUsage) {

		static MyPurchase of(Participation participation, boolean host, @Nullable AnalysisUsage analysisUsage) {
			List<ItemResult> items = participation.getItems().stream().map(ItemResult::from).toList();
			int total = participation.getItems().stream().map(OrderItem::getActualQuantity).filter(Objects::nonNull)
					.mapToInt(Integer::intValue).sum();
			return new MyPurchase(items, total, host ? null : participation.getRequestedAmount(), analysisUsage);
		}

	}

	public record ItemResult(Long orderItemId, @Nullable Integer actualQuantity, @Nullable String shortageReason,
			PurchaseResult result) {

		static ItemResult from(OrderItem item) {
			return new ItemResult(item.getId(), item.getActualQuantity(), item.getShortageReason(), item.purchaseResult());
		}

	}

	@Schema(name = "MyOrderResponseItem")
	public record Item(Long orderItemId, Long menuId, String menuName, int basePrice, List<Option> options,
			int unitPrice, int quantity, long lineAmount) {

		static Item from(OrderItem item) {
			return new Item(item.getId(), item.getMenu().getId(), item.getMenuName(), item.getBasePrice(),
					item.getOptions().stream().map(Option::from).toList(), item.getUnitPrice(), item.getQuantity(),
					item.lineAmount());
		}

	}

	@Schema(name = "MyOrderResponseOption")
	public record Option(Long optionId, String groupName, String optionName, int extraPrice) {

		static Option from(OrderItemOption option) {
			return new Option(option.getMenuOptionId(), option.getGroupName(), option.getOptionName(),
					option.getExtraPrice());
		}

	}

}
