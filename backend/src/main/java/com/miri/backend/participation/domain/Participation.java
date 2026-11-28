package com.miri.backend.participation.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.recruitment.domain.Recruitment;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원의 모집 참여이자 주문서. 품목이 1개 이상일 때만 존재한다(BP-03). 품목은 이 엔티티를 통해서만 바꾼다.
 */
@Entity
@Table(name = "participation")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Participation extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "recruitment_id", nullable = false, updatable = false)
	private Recruitment recruitment;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id", nullable = false, updatable = false)
	private Member member;

	/**
	 * 담당자가 직접 입력하는 요청 금액(G2). NULL은 미입력이고 담당자 본인은 항상 NULL이다(I7).
	 * 전량 미구매 참여자의 자동 0원은 저장하지 않고 계산하며, 확정 시에만 0을 저장한다(G3).
	 */
	@Column(name = "requested_amount")
	private @Nullable Integer requestedAmount;

	/** 금액이 입력된 뒤 실제 수량이 바뀌어 다시 확인해야 하는지(G4). 금액이 없으면 항상 false다. */
	@Column(name = "amount_recheck_required", nullable = false)
	private boolean amountRecheckRequired;

	@OneToMany(mappedBy = "participation", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("id")
	private List<OrderItem> items = new ArrayList<>();

	private Participation(Recruitment recruitment, Member member) {
		Assert.notNull(recruitment, "recruitment must not be null");
		Assert.notNull(member, "member must not be null");
		this.recruitment = recruitment;
		this.member = member;
	}

	public static Participation create(Recruitment recruitment, Member member) {
		return new Participation(recruitment, member);
	}

	public List<OrderItem> getItems() {
		return Collections.unmodifiableList(items);
	}

	public int totalQuantity() {
		return items.stream().mapToInt(OrderItem::getQuantity).sum();
	}

	public long expectedAmount() {
		return items.stream().mapToLong(OrderItem::lineAmount).sum();
	}

	/** 품목이 모두 미구매(0)로 확인됐는지. 비담당 참여자이면 자동 0원 대상이다(PAY-09). */
	public boolean isFullyUnpurchased() {
		return !items.isEmpty() && items.stream().allMatch(item -> item.purchaseResult() == PurchaseResult.NOT_PURCHASED);
	}

	/** 일부 구매나 미구매로 기록된 품목이 있는지(BP-11). */
	public boolean hasPurchaseExceptions() {
		return items.stream().anyMatch(item -> item.purchaseResult().isException());
	}

	/** 한 품목의 실제 구매 수량과 사유. */
	public record ItemPurchase(OrderItem item, int actualQuantity, @Nullable String shortageReason) {
	}

	/**
	 * 이 참여의 품목들에 실제 구매 수량과 사유를 기록하고 금액 상태를 갱신한다. 모집이 구매 진행 중인지는 호출 전에 검사해야 한다.
	 * 요청의 품목 변경을 모두 적용한 뒤 최종 수량으로 금액 상태를 한 번만 판단하므로, 품목 순서가 달라도 결과가 같다(Task 6-3).
	 */
	public void recordPurchases(List<ItemPurchase> purchases) {
		purchases.forEach(purchase -> Assert.isTrue(items.contains(purchase.item()),
				"item must belong to this participation"));
		Map<OrderItem, @Nullable Integer> before = actualQuantities();
		purchases.forEach(purchase -> purchase.item().recordPurchase(purchase.actualQuantity(), purchase.shortageReason()));
		afterPurchaseChange(before);
	}

	public void recordPurchase(OrderItem item, int actualQuantity, @Nullable String shortageReason) {
		recordPurchases(List.of(new ItemPurchase(item, actualQuantity, shortageReason)));
	}

	/** 모든 품목을 정상 구매로 기록한다(BP-11). 예외 결과를 덮어써도 되는지는 호출 전에 확인해야 한다. */
	public void applyNormalPurchase() {
		Map<OrderItem, @Nullable Integer> before = actualQuantities();
		items.forEach(item -> item.recordPurchase(item.getQuantity(), null));
		afterPurchaseChange(before);
	}

	/**
	 * 담당자가 요청 금액을 입력한다(G2). 담당자 본인인지와 금액 범위는 호출 전에 검사해야 한다.
	 * 자동 0원 대상은 수정할 수 없다(PAY-09). 저장하면 재확인을 해제한다. 같은 금액이어도 해제한다(J2).
	 */
	public void enterRequestedAmount(int requestedAmount) {
		if (isFullyUnpurchased()) {
			throw new BusinessException(ErrorCode.AMOUNT_NOT_EDITABLE);
		}
		this.requestedAmount = requestedAmount;
		this.amountRecheckRequired = false;
	}

	/** 구매 확정 시 자동 0원을 저장한다(G3). 담당자 본인에게는 호출하지 않는다. */
	public void settleAutoZeroAmount() {
		if (isFullyUnpurchased()) {
			this.requestedAmount = 0;
		}
	}

	/**
	 * 변경을 모두 적용한 뒤의 최종 상태로 한 번 판단한다. 수량이 바뀌었는지는 참여의 품목 전체를 변경 전과 비교한다.
	 * 최종적으로 전량 미구매이면 입력 금액과 재확인 표시를 지운다(보완 1). 다시 구매가 생기면 금액이 비어 있으므로 재입력이
	 * 필요하다(PAY-11). 그 밖에는 금액이 입력된 상태에서 수량이 바뀌었으면 금액을 유지하고 재확인을 표시한다(G4).
	 * 담당자는 금액이 없으므로 바뀌지 않는다.
	 */
	private void afterPurchaseChange(Map<OrderItem, @Nullable Integer> before) {
		boolean quantityChanged = items.stream()
				.anyMatch(item -> !Objects.equals(before.get(item), item.getActualQuantity()));
		if (isFullyUnpurchased()) {
			this.requestedAmount = null;
			this.amountRecheckRequired = false;
		}
		else if (quantityChanged && requestedAmount != null) {
			this.amountRecheckRequired = true;
		}
	}

	private Map<OrderItem, @Nullable Integer> actualQuantities() {
		Map<OrderItem, @Nullable Integer> quantities = new IdentityHashMap<>();
		items.forEach(item -> quantities.put(item, item.getActualQuantity()));
		return quantities;
	}

	/**
	 * 주문 전체를 교체한다(P1). 남는 조합은 수량만 바꾸고 스냅샷을 유지하며(P4), 빠진 조합은 지우고, 새 조합은 추가한다.
	 * 호출 전에 검증과 정원 검사를 마쳐야 한다.
	 */
	public void replaceItems(Map<OrderCombination, Integer> quantities, List<OrderItem> newItems) {
		Assert.isTrue(!quantities.isEmpty() || !newItems.isEmpty(), "order must have at least one item");
		Set<OrderCombination> kept = quantities.keySet();
		items.removeIf(item -> !kept.contains(item.combination()));
		items.forEach(item -> item.changeQuantity(quantities.get(item.combination())));
		newItems.forEach(item -> {
			item.assignTo(this);
			items.add(item);
		});
	}

}
