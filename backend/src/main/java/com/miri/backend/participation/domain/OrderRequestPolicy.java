package com.miri.backend.participation.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.recruitment.domain.RecruitmentPolicy;

/**
 * DB 없이 판단하는 주문 요청 규칙. 모집글을 잠그기 전에 검사한다.
 */
public final class OrderRequestPolicy {

	/**
	 * 한 주문의 줄 수와 한 줄의 수량 상한. 정원이 최대 30(R3)이고 수량은 1 이상이므로 이를 넘는 요청은 정원 검사를 통과할 수 없다.
	 * 정원 검사 전에 거부해 합계 계산의 오버플로와 불필요한 조회를 막는다.
	 */
	public static final int MAX_LINES = RecruitmentPolicy.MAX_QUANTITY_LIMIT;

	public static final int MAX_LINE_QUANTITY = RecruitmentPolicy.MAX_QUANTITY_LIMIT;

	private OrderRequestPolicy() {
	}

	public static void validate(List<OrderLine> lines) {
		if (lines.isEmpty() || lines.size() > MAX_LINES) {
			throw new BusinessException(ErrorCode.INVALID_ORDER_ITEMS);
		}
		Set<OrderCombination> combinations = new HashSet<>();
		for (OrderLine line : lines) {
			if (line.quantity() < 1 || line.quantity() > MAX_LINE_QUANTITY) {
				throw new BusinessException(ErrorCode.INVALID_ORDER_ITEMS);
			}
			if (new HashSet<>(line.optionIds()).size() != line.optionIds().size()) {
				throw new BusinessException(ErrorCode.INVALID_MENU_OPTION);
			}
			// 같은 메뉴·옵션 조합은 한 줄로 보낸다(P2). 옵션 순서만 다른 줄도 같은 조합이다.
			if (!combinations.add(line.combination())) {
				throw new BusinessException(ErrorCode.INVALID_ORDER_ITEMS);
			}
		}
	}

}
