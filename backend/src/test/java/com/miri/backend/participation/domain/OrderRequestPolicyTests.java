package com.miri.backend.participation.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

class OrderRequestPolicyTests {

	@Test
	void acceptsDistinctCombinations() {
		assertThatCode(() -> OrderRequestPolicy.validate(List.of(
				new OrderLine(100L, List.of(5000L), 2),
				new OrderLine(100L, List.of(5001L), 1),
				new OrderLine(100L, List.of(5000L, 5010L), 30),
				new OrderLine(101L, List.of(), 1)))).doesNotThrowAnyException();
	}

	@Test
	void rejectsEmptyOrTooManyLines() {
		assertRejected(List.of(), ErrorCode.INVALID_ORDER_ITEMS);
		List<OrderLine> lines = new ArrayList<>(IntStream.rangeClosed(1, 31)
				.mapToObj(i -> new OrderLine((long) i, List.of(), 1)).toList());
		assertRejected(lines, ErrorCode.INVALID_ORDER_ITEMS);
		assertThatCode(() -> OrderRequestPolicy.validate(lines.subList(0, 30))).doesNotThrowAnyException();
	}

	@Test
	void rejectsQuantityOutOfRange() {
		assertRejected(List.of(new OrderLine(100L, List.of(), 0)), ErrorCode.INVALID_ORDER_ITEMS);
		assertRejected(List.of(new OrderLine(100L, List.of(), 31)), ErrorCode.INVALID_ORDER_ITEMS);
		assertRejected(List.of(new OrderLine(100L, List.of(), Integer.MAX_VALUE)), ErrorCode.INVALID_ORDER_ITEMS);
	}

	@Test
	void rejectsDuplicateOptionInLine() {
		assertRejected(List.of(new OrderLine(100L, List.of(5000L, 5000L), 1)), ErrorCode.INVALID_MENU_OPTION);
	}

	// P2: 같은 메뉴·옵션 조합은 한 줄로 보낸다. 옵션 순서는 조합을 바꾸지 않는다.
	@Test
	void rejectsSameCombinationInTwoLines() {
		assertRejected(List.of(new OrderLine(100L, List.of(5000L, 5010L), 1), new OrderLine(100L, List.of(5010L, 5000L), 1)),
				ErrorCode.INVALID_ORDER_ITEMS);
		assertRejected(List.of(new OrderLine(101L, List.of(), 1), new OrderLine(101L, List.of(), 2)),
				ErrorCode.INVALID_ORDER_ITEMS);
	}

	private static void assertRejected(List<OrderLine> lines, ErrorCode errorCode) {
		assertThatThrownBy(() -> OrderRequestPolicy.validate(lines)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(errorCode);
	}

}
