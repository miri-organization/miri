package com.miri.backend.participation.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.recruitment.domain.Recruitment;

/**
 * 실제 구매 수량 기록과 그에 따른 요청 금액 상태(구매 정책 4·5·6장).
 */
class PurchaseRecordingTests {

	private OrderItem coffee;

	private OrderItem croffle;

	private Participation participation;

	@BeforeEach
	void setUp() {
		coffee = OrderItem.create(menu("아메리카노", 1500), List.of(), 3);
		croffle = OrderItem.create(menu("크로플", 3000), List.of(), 1);
		participation = Participation.create(BeanUtils.instantiateClass(Recruitment.class),
				Member.create("lee@example.com", "lee"));
		participation.replaceItems(Map.of(), List.of(coffee, croffle));
	}

	@ParameterizedTest
	@CsvSource(nullValues = "NULL", value = { "NULL, UNCONFIRMED", "3, PURCHASED", "1, PARTIAL", "2, PARTIAL",
			"0, NOT_PURCHASED" })
	void derivesResultFromQuantities(Integer actual, PurchaseResult expected) {
		if (actual != null) {
			participation.recordPurchase(coffee, actual, null);
		}

		assertThat(coffee.purchaseResult()).isEqualTo(expected);
	}

	@ParameterizedTest
	@CsvSource({ "-1", "4" })
	void rejectsQuantityOutsideOrderedRange(int actual) {
		assertThatThrownBy(() -> participation.recordPurchase(coffee, actual, null)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(ErrorCode.INVALID_ACTUAL_QUANTITY);
		assertThat(coffee.getActualQuantity()).isNull();
	}

	// G7: 정상 구매가 되면 보낸 사유와 관계없이 사유를 지운다.
	@Test
	void dropsReasonWhenFullyPurchased() {
		participation.recordPurchase(coffee, 2, "샷 부족");
		assertThat(coffee.getShortageReason()).isEqualTo("샷 부족");

		participation.recordPurchase(coffee, 3, "샷 부족");

		assertThat(coffee.getShortageReason()).isNull();
	}

	// 사유 누락은 확정 시점에 검사하므로 저장은 허용한다.
	@Test
	void allowsShortageWithoutReasonUntilConfirmation() {
		participation.recordPurchase(coffee, 0, null);

		assertThat(coffee.purchaseResult()).isEqualTo(PurchaseResult.NOT_PURCHASED);
		assertThat(coffee.getShortageReason()).isNull();
	}

	@Test
	void requiresItemOfSameParticipation() {
		OrderItem other = OrderItem.create(menu("다른 메뉴", 1000), List.of(), 1);

		assertThatThrownBy(() -> participation.recordPurchase(other, 1, null))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void calculatesPurchasedAmountFromRecordedQuantity() {
		assertThat(coffee.purchasedAmount()).isZero();

		participation.recordPurchase(coffee, 2, null);

		assertThat(coffee.purchasedAmount()).isEqualTo(3000);
	}

	// G4: 금액이 입력된 뒤 수량이 바뀌면 재확인이 필요하다. 같은 값으로 다시 저장하면 바뀐 것이 아니다.
	@Test
	void requiresAmountRecheckOnlyWhenQuantityChanges() {
		participation.recordPurchase(coffee, 3, null);
		setAmount(4500);

		participation.recordPurchase(coffee, 3, null);
		assertThat(participation.isAmountRecheckRequired()).isFalse();

		participation.recordPurchase(coffee, 2, "품절");
		assertThat(participation.isAmountRecheckRequired()).isTrue();
		assertThat(participation.getRequestedAmount()).isEqualTo(4500);
	}

	// 미확인에서 처음 기록하는 것도 수량 변경이다.
	@Test
	void requiresRecheckWhenRecordingUnconfirmedItemAfterAmount() {
		setAmount(3000);

		participation.recordPurchase(croffle, 1, null);

		assertThat(participation.isAmountRecheckRequired()).isTrue();
	}

	@Test
	void doesNotMarkRecheckWithoutAmount() {
		participation.recordPurchase(coffee, 1, "품절");

		assertThat(participation.isAmountRecheckRequired()).isFalse();
		assertThat(participation.getRequestedAmount()).isNull();
	}

	// 보완 1: 전량 미구매가 되면 입력 금액과 재확인 표시를 초기화하고, 다시 구매가 생겨도 금액은 비어 있다.
	@Test
	void resetsAmountWhenFullyUnpurchasedAndRequiresNewAmountAfterPurchase() {
		participation.recordPurchase(coffee, 3, null);
		participation.recordPurchase(croffle, 1, null);
		setAmount(7500);
		participation.recordPurchase(coffee, 0, "품절");
		assertThat(participation.isAmountRecheckRequired()).isTrue();

		participation.recordPurchase(croffle, 0, "품절");

		assertThat(participation.isFullyUnpurchased()).isTrue();
		assertThat(participation.getRequestedAmount()).isNull();
		assertThat(participation.isAmountRecheckRequired()).isFalse();

		participation.recordPurchase(croffle, 1, null);

		assertThat(participation.isFullyUnpurchased()).isFalse();
		assertThat(participation.getRequestedAmount()).isNull();
		assertThat(participation.isAmountRecheckRequired()).isFalse();
	}

	// 미확인 품목이 남아 있으면 전량 미구매가 아니다.
	@Test
	void isNotFullyUnpurchasedWhileAnyItemUnconfirmed() {
		participation.recordPurchase(coffee, 0, "품절");

		assertThat(participation.isFullyUnpurchased()).isFalse();
	}

	@Test
	void appliesNormalPurchaseToAllItems() {
		participation.recordPurchase(coffee, 1, "품절");
		setAmount(1500);

		participation.applyNormalPurchase();

		assertThat(coffee.getActualQuantity()).isEqualTo(3);
		assertThat(coffee.getShortageReason()).isNull();
		assertThat(croffle.getActualQuantity()).isEqualTo(1);
		assertThat(participation.hasPurchaseExceptions()).isFalse();
		assertThat(participation.isAmountRecheckRequired()).isTrue();
	}

	@Test
	void doesNotMarkRecheckWhenNormalPurchaseChangesNothing() {
		participation.applyNormalPurchase();
		setAmount(7500);

		participation.applyNormalPurchase();

		assertThat(participation.isAmountRecheckRequired()).isFalse();
	}

	@Test
	void detectsExceptionResults() {
		assertThat(participation.hasPurchaseExceptions()).isFalse();
		participation.recordPurchase(coffee, 3, null);
		assertThat(participation.hasPurchaseExceptions()).isFalse();

		participation.recordPurchase(croffle, 0, null);

		assertThat(participation.hasPurchaseExceptions()).isTrue();
	}

	// 금액 입력 API는 6-2b이므로 테스트에서 직접 넣는다.
	private void setAmount(int amount) {
		ReflectionTestUtils.setField(participation, "requestedAmount", amount);
	}

	private static Menu menu(String name, int basePrice) {
		Menu menu = BeanUtils.instantiateClass(Menu.class);
		ReflectionTestUtils.setField(menu, "name", name);
		ReflectionTestUtils.setField(menu, "basePrice", basePrice);
		return menu;
	}

}
