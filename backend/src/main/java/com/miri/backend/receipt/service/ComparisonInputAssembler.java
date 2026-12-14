package com.miri.backend.receipt.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.cafe.domain.MenuOption;
import com.miri.backend.cafe.domain.MenuOptionGroup;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.receipt.comparison.CatalogMenu;
import com.miri.backend.receipt.comparison.ComparisonInput;
import com.miri.backend.receipt.comparison.OptionLabel;
import com.miri.backend.receipt.comparison.OrderedItem;
import com.miri.backend.receipt.comparison.ReceiptLayout;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.recruitment.domain.Recruitment;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;

/**
 * 기존 비교기({@code ReceiptComparator})의 입력을 DB에서 조립한다(Task 8-4c).
 *
 * <ul>
 * <li><b>주문</b>: 모집의 마감 주문 원본. 품목마다 주문 시점 스냅샷(메뉴명, 옵션의 그룹명·옵션명)과 사전 주문 수량만 옮긴다.
 * 실제 구매 수량, 미구매 사유, 가격은 비교 입력이 아니다. 결제 필수 모집의 범위는 {@link ComparisonTargets}가 정한다.</li>
 * <li><b>카탈로그</b>: 모집 카페의 모든 메뉴·옵션 그룹·옵션. 판매 중단 항목도 넣는다. 빠지면 후보의 대안이 줄어 잘못 확정할
 * 수 있기 때문이다(비교 설계서). 메뉴의 판매 여부는 메뉴와 카테고리가 모두 판매 중인지다.</li>
 * </ul>
 *
 * <p>쿼리는 주문 1번(옵션은 배치 로딩), 카탈로그 3번으로 참여자·메뉴 수와 무관하다. 결과 반영 트랜잭션이 모집 잠금을 얻은
 * 뒤 호출해 잠금 이후의 최신 커밋을 읽는다.
 */
@Component
@RequiredArgsConstructor
public class ComparisonInputAssembler {

	private final ParticipationRepository participations;

	private final ComparisonTargets targets;

	private final EntityManager entityManager;

	public ComparisonInput assemble(Recruitment recruitment) {
		return assemble(recruitment, ReceiptLayout.COMMON);
	}

	ComparisonInput assemble(Recruitment recruitment, ReceiptAnalysis analysis) {
		return assemble(recruitment, ReceiptLayout.forAnalysis(analysis.getMatcherVersion(), analysis.getPromptVersion()));
	}

	private ComparisonInput assemble(Recruitment recruitment, ReceiptLayout layout) {
		long cafeId = recruitment.getCafe().getId();
		return new ComparisonInput(cafeId, orderedItems(recruitment), catalog(cafeId), layout);
	}

	private List<OrderedItem> orderedItems(Recruitment recruitment) {
		Optional<Set<Long>> targetMembers = targets.purchaseTargetMemberIds(recruitment);
		return participations.findAllWithMemberAndItems(recruitment.getId()).stream()
				.filter(participation -> targetMembers.map(ids -> ids.contains(participation.getMember().getId()))
						.orElse(true))
				.map(Participation::getItems)
				.flatMap(List::stream)
				.map(ComparisonInputAssembler::ordered)
				.toList();
	}

	private static OrderedItem ordered(OrderItem item) {
		// 옵션 스냅샷은 엔티티에서 옵션 ID 오름차순으로 읽는다. 조합의 정렬 순서와 같다.
		List<OptionLabel> labels = item.getOptions().stream()
				.sorted(Comparator.comparing(OrderItemOption::getMenuOptionId))
				.map(option -> new OptionLabel(option.getMenuOptionId(), option.getGroupName(), option.getOptionName()))
				.toList();
		return new OrderedItem(item.getId(), item.combination(), item.getMenuName(), labels, item.getQuantity());
	}

	private List<CatalogMenu> catalog(long cafeId) {
		List<Menu> menus = entityManager.createQuery("""
				select m from Menu m join fetch m.category c
				where c.cafe.id = :cafeId
				order by m.id
				""", Menu.class).setParameter("cafeId", cafeId).getResultList();
		if (menus.isEmpty()) {
			return List.of();
		}
		List<Long> menuIds = menus.stream().map(Menu::getId).toList();
		Map<Long, List<MenuOptionGroup>> groups = entityManager.createQuery("""
				select g from MenuOptionGroup g
				where g.menu.id in :menuIds
				order by g.id
				""", MenuOptionGroup.class).setParameter("menuIds", menuIds).getResultList().stream()
				.collect(Collectors.groupingBy(group -> group.getMenu().getId()));
		Map<Long, List<MenuOption>> options = entityManager.createQuery("""
				select o from MenuOption o join fetch o.group g
				where g.menu.id in :menuIds
				order by o.id
				""", MenuOption.class).setParameter("menuIds", menuIds).getResultList().stream()
				.collect(Collectors.groupingBy(option -> option.getGroup().getId()));
		return menus.stream().map(menu -> new CatalogMenu(menu.getId(), cafeId, menu.getName(),
				menu.isActive() && menu.getCategory().isActive(),
				groups.getOrDefault(menu.getId(), List.of()).stream()
						.map(group -> new CatalogMenu.CatalogGroup(group.getId(), group.getName(), group.getMinSelect(),
								group.getMaxSelect(), options.getOrDefault(group.getId(), List.of()).stream()
										.map(option -> new CatalogMenu.CatalogOption(option.getId(), option.getName(),
												option.isActive()))
										.toList()))
						.toList()))
				.toList();
	}

}
