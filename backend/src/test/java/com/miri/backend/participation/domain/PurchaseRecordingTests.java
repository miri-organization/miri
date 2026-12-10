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

	// Task 6-3: 한 번에 기록하면 도중의 전량 미구매 상태로 금액을 지우지 않는다. 품목 순서와 관계없이 최종 상태가 같다.
	@ParameterizedTest
	@CsvSource({ "true", "false" })
	void judgesAmountOnceByFinalQuantities(boolean coffeeFirst) {
		participation.recordPurchase(coffee, 3, null);
		participation.recordPurchase(croffle, 0, "품절");
		setAmount(4500);
		Participation.ItemPurchase toZero = new Participation.ItemPurchase(coffee, 0, "품절");
		Participation.ItemPurchase toOne = new Participation.ItemPurchase(croffle, 1, null);

		participation.recordPurchases(coffeeFirst ? List.of(toZero, toOne) : List.of(toOne, toZero));

		assertThat(participation.getRequestedAmount()).isEqualTo(4500);
		assertThat(participation.isAmountRecheckRequired()).isTrue();
		assertThat(coffee.getActualQuantity()).isZero();
		assertThat(croffle.getActualQuantity()).isEqualTo(1);
	}

	// 변경 여부는 참여의 품목 전체를 변경 전과 비교한다. 같은 값으로만 다시 기록하면 재확인이 필요 없다.
	@Test
	void doesNotMarkRecheckWhenBatchChangesNothing() {
		participation.recordPurchase(coffee, 2, "품절");
		participation.recordPurchase(croffle, 1, null);
		setAmount(4500);

		participation.recordPurchases(List.of(new Participation.ItemPurchase(croffle, 1, null),
				new Participation.ItemPurchase(coffee, 2, "다른 사유")));

		assertThat(participation.isAmountRecheckRequired()).isFalse();
		assertThat(coffee.getShortageReason()).isEqualTo("다른 사유");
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

	// 수동 금액을 저장하면 재확인을 해제한다. 같은 금액이어도 다시 확인한 것이다(J2).
	@Test
	void entersAmountAndClearsRecheck() {
		participation.applyNormalPurchase();
		participation.enterRequestedAmount(7000);
		participation.recordPurchase(coffee, 2, "품절");
		assertThat(participation.isAmountRecheckRequired()).isTrue();

		participation.enterRequestedAmount(7000);

		assertThat(participation.getRequestedAmount()).isEqualTo(7000);
		assertThat(participation.hasManualRequestedAmount()).isTrue();
		assertThat(participation.isAmountRecheckRequired()).isFalse();
	}

	// 자동 계산 금액: 기록된 실제 수량 × 스냅샷 가격. 미확인·미구매 품목은 0이다.
	@Test
	void calculatesAutoAmountFromActualQuantities() {
		assertThat(participation.autoRequestedAmount()).isZero();
		participation.recordPurchase(coffee, 2, "품절");
		assertThat(participation.autoRequestedAmount()).isEqualTo(3000);
		participation.recordPurchase(croffle, 0, "품절");
		assertThat(participation.autoRequestedAmount()).isEqualTo(3000);
		participation.recordPurchase(croffle, 1, null);
		assertThat(participation.autoRequestedAmount()).isEqualTo(6000);
		assertThat(participation.hasManualRequestedAmount()).isFalse();
	}

	// 자동 계산 금액은 수량을 따라가므로 수량이 바뀌어도 재확인이 필요 없다.
	@Test
	void autoAmountNeedsNoRecheck() {
		participation.applyNormalPurchase();
		participation.recordPurchase(coffee, 2, "품절");

		assertThat(participation.isAmountRecheckRequired()).isFalse();
		assertThat(participation.getRequestedAmount()).isNull();
		assertThat(participation.autoRequestedAmount()).isEqualTo(6000);
	}

	// 자동 계산 금액과 같은 금액을 입력하면 수동 금액으로 남기지 않는다.
	@Test
	void enteringAutoAmountKeepsAuto() {
		participation.applyNormalPurchase();
		participation.enterRequestedAmount(7000);

		participation.enterRequestedAmount(7500);

		assertThat(participation.hasManualRequestedAmount()).isFalse();
		assertThat(participation.getRequestedAmount()).isNull();
	}

	// 수동 금액을 지우면 자동 계산 금액으로 돌아가고 재확인도 해제된다. 자동 0원 대상은 되돌릴 수 없다(PAY-09).
	@Test
	void resetsToAutoAmount() {
		participation.applyNormalPurchase();
		participation.enterRequestedAmount(7000);
		participation.recordPurchase(coffee, 2, "품절");
		assertThat(participation.isAmountRecheckRequired()).isTrue();

		participation.resetRequestedAmount();

		assertThat(participation.getRequestedAmount()).isNull();
		assertThat(participation.isAmountRecheckRequired()).isFalse();

		participation.recordPurchase(coffee, 0, "품절");
		participation.recordPurchase(croffle, 0, "품절");
		assertThatThrownBy(participation::resetRequestedAmount).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(ErrorCode.AMOUNT_NOT_EDITABLE);
	}

	// 일부라도 구매했으면 0원을 직접 입력할 수 있다. 미확인 품목이 있어도 입력할 수 있다.
	@Test
	void acceptsEnteredZeroUnlessFullyUnpurchased() {
		participation.recordPurchase(coffee, 0, "품절");
		participation.recordPurchase(croffle, 1, null);

		participation.enterRequestedAmount(0);

		assertThat(participation.getRequestedAmount()).isZero();
		assertThat(participation.hasManualRequestedAmount()).isTrue();
	}

	@Test
	void rejectsAmountForFullyUnpurchased() {
		participation.recordPurchase(coffee, 0, "품절");
		participation.recordPurchase(croffle, 0, "품절");

		assertThatThrownBy(() -> participation.enterRequestedAmount(0)).isInstanceOf(BusinessException.class)
				.extracting("errorCode").isEqualTo(ErrorCode.AMOUNT_NOT_EDITABLE);
		assertThat(participation.getRequestedAmount()).isNull();
	}

	// 확정 시 적용 금액을 저장한다: 수동 금액이 없으면 자동 계산 금액, 전량 미구매는 0, 수동 금액은 그대로.
	@Test
	void settlesAppliedAmount() {
		participation.recordPurchase(coffee, 2, "품절");
		participation.recordPurchase(croffle, 1, null);
		participation.settleRequestedAmount();
		assertThat(participation.getRequestedAmount()).isEqualTo(6000);

		Participation unpurchased = Participation.create(BeanUtils.instantiateClass(Recruitment.class),
				Member.create("park@example.com", "park"));
		OrderItem latte = OrderItem.create(menu("라떼", 2500), List.of(), 1);
		unpurchased.replaceItems(Map.of(), List.of(latte));
		unpurchased.recordPurchase(latte, 0, "품절");
		unpurchased.settleRequestedAmount();
		assertThat(unpurchased.getRequestedAmount()).isZero();

		Participation manual = Participation.create(BeanUtils.instantiateClass(Recruitment.class),
				Member.create("choi@example.com", "choi"));
		OrderItem mocha = OrderItem.create(menu("모카", 4000), List.of(), 1);
		manual.replaceItems(Map.of(), List.of(mocha));
		manual.applyNormalPurchase();
		manual.enterRequestedAmount(3500);
		manual.settleRequestedAmount();
		assertThat(manual.getRequestedAmount()).isEqualTo(3500);
	}

	// 참고 금액은 long이다. 한 잔 가격이 INT 최댓값인 2잔도 넘치지 않는다.
	@Test
	void calculatesPurchasedAmountBeyondIntRange() {
		OrderItem expensive = OrderItem.create(menu("비싼 메뉴", Integer.MAX_VALUE), List.of(), 2);
		participation.replaceItems(Map.of(), List.of(expensive));

		participation.recordPurchase(expensive, 2, null);

		assertThat(expensive.purchasedAmount()).isEqualTo(2L * Integer.MAX_VALUE);
	}

	// 금액 상태를 직접 만든다.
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
