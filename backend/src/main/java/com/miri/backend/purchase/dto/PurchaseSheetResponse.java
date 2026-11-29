package com.miri.backend.purchase.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.domain.PurchaseResult;
import com.miri.backend.purchase.domain.ConfirmBlocker;
import com.miri.backend.purchase.domain.PurchaseConditions;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 담당자 구매 시트(구매 정책 7장, G10). 참여자는 닉네임과 담당자 여부로만 표시하고 회원 ID와 이메일은 응답하지 않는다.
 * 이름과 가격은 주문 시점 스냅샷이다.
 */
public record PurchaseSheetResponse(Long recruitmentId, RecruitmentStatus status, List<Participant> participants,
		int totalQuantity, int totalActualQuantity, List<ConfirmBlocker> blockers, boolean nothingToDeliver) {

	/** 참여는 참여 순, 품목은 주문 순으로 정렬되어 있어야 한다. 회원과 품목이 로딩되어 있어야 한다. */
	public static PurchaseSheetResponse of(Recruitment recruitment, List<Participation> participations) {
		Long hostId = recruitment.getHost().getId();
		List<Participant> participants = participations.stream()
				.map(participation -> Participant.of(participation, PurchaseConditions.isHost(participation, hostId)))
				.toList();
		List<OrderItem> items = participations.stream().flatMap(participation -> participation.getItems().stream())
				.toList();
		int totalActualQuantity = items.stream().map(OrderItem::getActualQuantity).filter(Objects::nonNull)
				.mapToInt(Integer::intValue).sum();
		// 확정 조건은 구매 진행 중에만 의미가 있다.
		List<ConfirmBlocker> blockers = recruitment.getStatus() == RecruitmentStatus.PURCHASING
				? PurchaseConditions.unmet(hostId, participations)
				: List.of();
		// 전달할 음료 없음은 확정 이후에만 의미가 있다(J3).
		boolean nothingToDeliver = recruitment.isPurchaseConfirmed()
				&& PurchaseConditions.nothingToDeliver(hostId, participations);
		return new PurchaseSheetResponse(recruitment.getId(), recruitment.getStatus(), participants,
				items.stream().mapToInt(OrderItem::getQuantity).sum(), totalActualQuantity, blockers, nothingToDeliver);
	}

	/**
	 * 자동 0원(전량 미구매 비담당 참여자)은 저장하지 않고 0으로 응답한다(보완 1). 담당자의 금액은 항상 null이다.
	 * {@code referenceAmount}는 기록된 실제 수량 × 스냅샷 한 잔 가격의 합인 참고값이며 저장하지 않는다(G2, I6).
	 */
	public record Participant(Long participationId, String nickname, boolean host, List<Item> items,
			@Nullable Integer requestedAmount, boolean autoZeroAmount, boolean amountRecheckRequired,
			long referenceAmount) {

		static Participant of(Participation participation, boolean host) {
			boolean autoZero = !host && participation.isFullyUnpurchased();
			return new Participant(participation.getId(), participation.getMember().getNickname(), host,
					participation.getItems().stream().map(Item::from).toList(),
					autoZero ? Integer.valueOf(0) : participation.getRequestedAmount(), autoZero,
					participation.isAmountRecheckRequired(),
					participation.getItems().stream().mapToLong(OrderItem::purchasedAmount).sum());
		}

	}

	@Schema(name = "PurchaseSheetResponseItem")
	public record Item(Long orderItemId, Long menuId, String menuName, List<Option> options, int unitPrice, int quantity,
			@Nullable Integer actualQuantity, @Nullable String shortageReason, PurchaseResult result) {

		static Item from(OrderItem item) {
			return new Item(item.getId(), item.getMenu().getId(), item.getMenuName(),
					item.getOptions().stream().map(Option::from).toList(), item.getUnitPrice(), item.getQuantity(),
					item.getActualQuantity(), item.getShortageReason(), item.purchaseResult());
		}

	}

	@Schema(name = "PurchaseSheetResponseOption")
	public record Option(Long optionId, String groupName, String optionName, int extraPrice) {

		static Option from(OrderItemOption option) {
			return new Option(option.getMenuOptionId(), option.getGroupName(), option.getOptionName(),
					option.getExtraPrice());
		}

	}

}
