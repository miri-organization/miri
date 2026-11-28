package com.miri.backend.participation.domain;

import java.util.ArrayList;
import java.util.List;

import org.hibernate.annotations.BatchSize;
import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 주문 품목. 메뉴명과 가격은 주문 시점의 스냅샷이며 이후 수량만 바뀐다(P4). 메뉴나 옵션을 바꾸면 다른 품목이 된다.
 * 실제 구매 수량과 미구매 사유는 구매 진행 중에 {@link Participation}을 통해서만 기록한다.
 */
@Entity
@Table(name = "order_item")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OrderItem extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "participation_id", nullable = false, updatable = false)
	private Participation participation;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "menu_id", nullable = false, updatable = false)
	private Menu menu;

	@Column(name = "menu_name", nullable = false, length = 60, updatable = false)
	private String menuName;

	@Column(name = "base_price", nullable = false, updatable = false)
	private int basePrice;

	/** 기본 가격과 옵션 추가 가격의 합. 저장 시점에 한 번 계산한다. */
	@Column(name = "unit_price", nullable = false, updatable = false)
	private int unitPrice;

	@Column(nullable = false)
	private int quantity;

	/** 실제 구매 수량. NULL은 미확인이며 0(미구매)과 구분한다(PUR-18). */
	@Column(name = "actual_quantity")
	private @Nullable Integer actualQuantity;

	@Column(name = "shortage_reason", length = 100)
	private @Nullable String shortageReason;

	@ElementCollection
	@CollectionTable(name = "order_item_option", joinColumns = @JoinColumn(name = "order_item_id"))
	@OrderBy("menuOptionId")
	@BatchSize(size = 50)
	private List<OrderItemOption> options = new ArrayList<>();

	private OrderItem(Menu menu, List<OrderItemOption> options, int quantity) {
		Assert.notNull(menu, "menu must not be null");
		Assert.isTrue(quantity >= 1, "quantity must be positive");
		this.menu = menu;
		this.menuName = menu.getName();
		this.basePrice = menu.getBasePrice();
		this.unitPrice = Math.addExact(menu.getBasePrice(),
				options.stream().mapToInt(OrderItemOption::getExtraPrice).reduce(0, Math::addExact));
		this.options.addAll(options);
		this.quantity = quantity;
	}

	/** 검증을 마친 메뉴와 옵션으로 현재 가격의 스냅샷을 만든다. */
	public static OrderItem create(Menu menu, List<OrderItemOption> options, int quantity) {
		return new OrderItem(menu, options, quantity);
	}

	public OrderCombination combination() {
		// 지연 로딩 프록시의 ID는 초기화 없이 읽는다.
		return OrderCombination.of(menu.getId(), options.stream().map(OrderItemOption::getMenuOptionId).toList());
	}

	public long lineAmount() {
		return (long) unitPrice * quantity;
	}

	public PurchaseResult purchaseResult() {
		if (actualQuantity == null) {
			return PurchaseResult.UNCONFIRMED;
		}
		if (actualQuantity == quantity) {
			return PurchaseResult.PURCHASED;
		}
		return actualQuantity == 0 ? PurchaseResult.NOT_PURCHASED : PurchaseResult.PARTIAL;
	}

	/** 기록된 실제 수량 × 스냅샷 한 잔 가격. 미확인이면 0이다(구매 정책 7장 참고 금액). */
	public long purchasedAmount() {
		return actualQuantity == null ? 0 : (long) unitPrice * actualQuantity;
	}

	/**
	 * 실제 구매 수량과 사유를 기록한다. 정상 구매이면 사유를 지운다(G7). 사유 형식은 호출 전에 검사해야 한다.
	 *
	 * @return 실제 수량이 바뀌었는지(미확인에서 기록한 경우 포함). 금액 재확인 판단에 쓴다(G4)
	 */
	boolean recordPurchase(int actualQuantity, @Nullable String shortageReason) {
		if (actualQuantity < 0 || actualQuantity > quantity) {
			throw new BusinessException(ErrorCode.INVALID_ACTUAL_QUANTITY);
		}
		boolean changed = this.actualQuantity == null || this.actualQuantity != actualQuantity;
		this.actualQuantity = actualQuantity;
		this.shortageReason = actualQuantity == quantity ? null : shortageReason;
		return changed;
	}

	void assignTo(Participation participation) {
		this.participation = participation;
	}

	void changeQuantity(int quantity) {
		Assert.isTrue(quantity >= 1, "quantity must be positive");
		this.quantity = quantity;
	}

}
