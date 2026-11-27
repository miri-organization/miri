package com.miri.backend.participation.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;
import com.miri.backend.member.domain.Member;
import com.miri.backend.recruitment.domain.Recruitment;

import jakarta.persistence.CascadeType;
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
