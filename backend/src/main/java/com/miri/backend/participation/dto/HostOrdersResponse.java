package com.miri.backend.participation.dto;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.recruitment.domain.Recruitment;

/**
 * 담당자의 주문 취합(P9, ORD-07·14). 참여자는 닉네임으로만 표시하고 회원 ID와 이메일은 응답하지 않는다.
 * 모든 이름과 금액은 현재 카탈로그가 아니라 주문 시점 스냅샷이다. 금액은 예상 금액이다(M8).
 */
public record HostOrdersResponse(Long recruitmentId, List<ParticipantOrder> participants, List<MenuTotal> menuTotals,
		int totalQuantity, long expectedAmount) {

	/** 참여는 참여 순, 품목은 주문 순으로 정렬되어 있어야 한다. 담당자와 회원이 로딩되어 있어야 한다. */
	public static HostOrdersResponse of(Recruitment recruitment, List<Participation> participations) {
		Long hostId = recruitment.getHost().getId();
		List<ParticipantOrder> participants = participations.stream()
				.map(participation -> ParticipantOrder.of(participation, participation.getMember().getId().equals(hostId)))
				.toList();
		// 참여 순서와 품목 주문 순서는 다를 수 있다(먼저 참여한 회원이 나중에 품목을 추가). 조합 합계는 전체 품목을
		// 주문 순(ID 순)으로 모아 "처음 주문된 순서"와 "가장 먼저 주문한 품목의 스냅샷"을 정한다.
		Map<OrderCombination, MenuTotalBuilder> totals = new LinkedHashMap<>();
		participations.stream().flatMap(participation -> participation.getItems().stream())
				.sorted(Comparator.comparing(OrderItem::getId))
				.forEach(item -> totals.computeIfAbsent(item.combination(), key -> new MenuTotalBuilder(item)).add(item));
		List<MenuTotal> menuTotals = totals.values().stream().map(MenuTotalBuilder::build).toList();
		return new HostOrdersResponse(recruitment.getId(), participants, menuTotals,
				participants.stream().mapToInt(ParticipantOrder::totalQuantity).sum(),
				participants.stream().mapToLong(ParticipantOrder::expectedAmount).sum());
	}

	public record ParticipantOrder(String nickname, boolean host, List<MyOrderResponse.Item> items, int totalQuantity,
			long expectedAmount) {

		static ParticipantOrder of(Participation participation, boolean host) {
			return new ParticipantOrder(participation.getMember().getNickname(), host,
					participation.getItems().stream().map(MyOrderResponse.Item::from).toList(),
					participation.totalQuantity(), participation.expectedAmount());
		}

	}

	/**
	 * 같은 메뉴·옵션 조합의 합계. 참여자마다 주문 시점이 달라 한 잔 가격이 다를 수 있으므로 한 잔 가격은 두지 않고,
	 * 금액은 각 품목의 스냅샷 금액을 더한다. 메뉴명과 옵션명은 이 조합을 가장 먼저 주문한 품목의 스냅샷이다.
	 */
	public record MenuTotal(Long menuId, String menuName, List<OptionName> options, int totalQuantity,
			long expectedAmount) {
	}

	public record OptionName(Long optionId, String groupName, String optionName) {
	}

	private static final class MenuTotalBuilder {

		private final OrderItem first;

		private int quantity;

		private long amount;

		MenuTotalBuilder(OrderItem first) {
			this.first = first;
		}

		MenuTotalBuilder add(OrderItem item) {
			quantity += item.getQuantity();
			amount += item.lineAmount();
			return this;
		}

		MenuTotal build() {
			List<OptionName> options = new ArrayList<>();
			first.getOptions().forEach(option -> options.add(
					new OptionName(option.getMenuOptionId(), option.getGroupName(), option.getOptionName())));
			return new MenuTotal(first.getMenu().getId(), first.getMenuName(), options, quantity, amount);
		}

	}

}
