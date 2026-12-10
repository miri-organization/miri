package com.miri.backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;

class PaymentPolicyTests {

	@ParameterizedTest
	@ValueSource(longs = { 100, 4500, 1_000_000 })
	void acceptsAmountWithinRange(long amount) {
		assertThat(PaymentPolicy.requireAmount(amount)).isEqualTo((int) amount);
	}

	// D15: 테스트 환경 PG는 99원을 승인했으므로(PoC P12) 서버가 막아야 한다.
	@ParameterizedTest
	@ValueSource(longs = { 99, 0, -1, 1_000_001, Long.MAX_VALUE })
	void rejectsAmountOutOfRange(long amount) {
		assertThatThrownBy(() -> PaymentPolicy.requireAmount(amount)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_AMOUNT_OUT_OF_RANGE);
	}

	// 토스 orderId 규칙: 6~64자, 영문·숫자·-·_·=. 회원 정보를 넣지 않는다.
	@Test
	void generatesUniqueTossCompatibleOrderIds() {
		Set<String> ids = new HashSet<>();
		for (int i = 0; i < 1000; i++) {
			String id = PaymentPolicy.newOrderId();
			assertThat(id).matches("miri-[A-Za-z0-9_-]{22}").hasSizeBetween(6, 64);
			ids.add(id);
		}
		assertThat(ids).hasSize(1000);
	}

	@Test
	void fingerprintIgnoresItemAndOptionOrder() {
		OrderItem latte = item(1L, 4500, 2, option(11L), option(12L));
		OrderItem cookie = item(2L, 3000, 1);
		OrderItem latteReordered = item(1L, 4500, 2, option(12L), option(11L));

		assertThat(PaymentPolicy.orderFingerprint(List.of(latte, cookie)))
				.isEqualTo(PaymentPolicy.orderFingerprint(List.of(cookie, latteReordered))).hasSize(32);
	}

	@Test
	void fingerprintChangesWhenOrderChanges() {
		byte[] base = PaymentPolicy.orderFingerprint(List.of(item(1L, 4500, 2, option(11L))));

		assertThat(PaymentPolicy.orderFingerprint(List.of(item(1L, 4500, 3, option(11L))))).isNotEqualTo(base);
		assertThat(PaymentPolicy.orderFingerprint(List.of(item(1L, 5000, 2, option(11L))))).isNotEqualTo(base);
		assertThat(PaymentPolicy.orderFingerprint(List.of(item(1L, 4500, 2, option(13L))))).isNotEqualTo(base);
		assertThat(PaymentPolicy.orderFingerprint(List.of(item(2L, 4500, 2, option(11L))))).isNotEqualTo(base);
		assertThat(PaymentPolicy.orderFingerprint(List.of(item(1L, 4500, 2, option(11L)), item(2L, 3000, 1))))
				.isNotEqualTo(base);
	}

	private static OrderItem item(Long menuId, int unitPrice, int quantity, OrderItemOption... options) {
		Menu menu = BeanUtils.instantiateClass(Menu.class);
		ReflectionTestUtils.setField(menu, "id", menuId);
		ReflectionTestUtils.setField(menu, "name", "메뉴" + menuId);
		ReflectionTestUtils.setField(menu, "basePrice", unitPrice);
		OrderItem item = OrderItem.create(menu, List.of(options), quantity);
		ReflectionTestUtils.setField(item, "unitPrice", unitPrice);
		return item;
	}

	private static OrderItemOption option(Long optionId) {
		return new OrderItemOption(optionId, "그룹", "옵션" + optionId, 0);
	}

}
