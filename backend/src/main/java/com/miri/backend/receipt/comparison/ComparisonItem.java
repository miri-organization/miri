package com.miri.backend.receipt.comparison;

import java.util.List;
import java.util.Objects;

import com.miri.backend.participation.domain.OrderCombination;

/**
 * 비교 항목 하나(계약서 §1 {@code comparison_item}). 생성 시 계약서의 CHECK 조건을 그대로 검사한다.
 *
 * @param targetKey 조합의 연결 키
 * @param kind 주문 조합({@code ORDERED}) 또는 주문 외 검증 조합({@code EXTRA})
 * @param combination 메뉴 ID와 오름차순 옵션 ID
 * @param menuName 주문 조합은 최초 주문 스냅샷, 추가 조합은 카탈로그 표시
 * @param optionLabels 옵션 ID 오름차순 표시 정보
 * @param orderedQuantity 사전 주문 합계. {@code ORDERED}는 양수, {@code EXTRA}는 0
 * @param knownQuantity 확인된 영수증 수량의 하한
 * @param receiptQuantity 확정할 수 있는 영수증 수량. 불확실하면 null이고, 있으면 {@code knownQuantity}와 같다
 * @param result 비교 결과
 */
public record ComparisonItem(TargetKey targetKey, Kind kind, OrderCombination combination, String menuName,
		List<OptionLabel> optionLabels, long orderedQuantity, long knownQuantity, Long receiptQuantity,
		Result result) {

	public ComparisonItem {
		Objects.requireNonNull(targetKey, "targetKey");
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(combination, "combination");
		Objects.requireNonNull(menuName, "menuName");
		Objects.requireNonNull(result, "result");
		optionLabels = List.copyOf(optionLabels);
		combination = new OrderCombination(combination.menuId(), List.copyOf(combination.optionIds()));
		if (!targetKey.equals(TargetKey.of(combination))
				|| !combination.optionIds().equals(combination.optionIds().stream().sorted().distinct().toList())
				|| !optionLabels.stream().map(OptionLabel::optionId).toList().equals(combination.optionIds())) {
			throw new IllegalArgumentException("Target key, options and labels must describe the same combination");
		}
		if (kind == Kind.ORDERED ? orderedQuantity < 1 : orderedQuantity != 0) {
			throw new IllegalArgumentException("ORDERED needs a positive ordered quantity and EXTRA needs zero");
		}
		if (knownQuantity < 0 || (receiptQuantity != null && receiptQuantity != knownQuantity)) {
			throw new IllegalArgumentException("Receipt quantity must equal the known quantity when present");
		}
		boolean valid = switch (result) {
			case MATCH -> kind == Kind.ORDERED && receiptQuantity != null && receiptQuantity == orderedQuantity;
			case MISMATCH -> knownQuantity > orderedQuantity
					|| (receiptQuantity != null && receiptQuantity != orderedQuantity);
			case UNKNOWN -> receiptQuantity == null && knownQuantity <= orderedQuantity;
		};
		if (!valid) {
			throw new IllegalArgumentException("Comparison result does not satisfy the contract quantities");
		}
	}

	public enum Kind {

		ORDERED,

		EXTRA

	}

	public enum Result {

		MATCH,

		MISMATCH,

		UNKNOWN

	}

}
