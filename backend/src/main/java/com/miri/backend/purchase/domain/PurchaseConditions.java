package com.miri.backend.purchase.domain;

import java.util.ArrayList;
import java.util.List;

import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.domain.PurchaseResult;

/**
 * 구매 확정 조건 평가(구매 정책 8장). 구매 시트의 남은 조건 안내와 확정 검사가 같은 평가를 쓴다.
 */
public final class PurchaseConditions {

	private PurchaseConditions() {
	}

	/**
	 * 충족하지 않은 조건을 검사 순서대로 돌려준다. 참여에는 회원과 품목이 로딩되어 있어야 한다.
	 * 전체 실제 수량 0은 미확인 품목이 없을 때만 넣는다(I7).
	 */
	public static List<ConfirmBlocker> unmet(Long hostId, List<Participation> participations) {
		List<OrderItem> items = participations.stream().flatMap(participation -> participation.getItems().stream())
				.toList();
		List<ConfirmBlocker> blockers = new ArrayList<>();
		boolean unconfirmed = items.stream().anyMatch(item -> item.purchaseResult() == PurchaseResult.UNCONFIRMED);
		if (unconfirmed) {
			blockers.add(ConfirmBlocker.ACTUAL_QUANTITY_UNCONFIRMED);
		}
		if (items.stream().anyMatch(item -> item.purchaseResult().isException() && item.getShortageReason() == null)) {
			blockers.add(ConfirmBlocker.SHORTAGE_REASON_MISSING);
		}
		if (!unconfirmed && items.stream().allMatch(item -> item.getActualQuantity() == 0)) {
			blockers.add(ConfirmBlocker.NOTHING_PURCHASED);
		}
		if (participations.stream().anyMatch(participation -> !isHost(participation, hostId)
				&& !participation.isFullyUnpurchased() && participation.getRequestedAmount() == null)) {
			blockers.add(ConfirmBlocker.REQUESTED_AMOUNT_MISSING);
		}
		if (participations.stream().anyMatch(Participation::isAmountRecheckRequired)) {
			blockers.add(ConfirmBlocker.AMOUNT_RECHECK_REQUIRED);
		}
		return blockers;
	}

	/** 확정 이후 담당자 외 참여자의 실제 수량 합이 0이면 전달할 음료가 없다(BP-16, 논리 설계 3장). */
	public static boolean nothingToDeliver(Long hostId, List<Participation> participations) {
		return participations.stream().filter(participation -> !isHost(participation, hostId))
				.flatMap(participation -> participation.getItems().stream())
				.mapToLong(item -> item.getActualQuantity() == null ? 0 : item.getActualQuantity()).sum() == 0;
	}

	public static boolean isHost(Participation participation, Long hostId) {
		// 지연 로딩 프록시의 ID는 초기화 없이 읽는다.
		return participation.getMember().getId().equals(hostId);
	}

}
