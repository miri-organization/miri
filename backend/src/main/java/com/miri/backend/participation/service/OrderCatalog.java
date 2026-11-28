package com.miri.backend.participation.service;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.miri.backend.cafe.domain.Menu;
import com.miri.backend.cafe.domain.MenuOption;
import com.miri.backend.cafe.domain.MenuOptionGroup;
import com.miri.backend.cafe.repository.MenuOptionGroupRepository;
import com.miri.backend.cafe.repository.MenuOptionRepository;
import com.miri.backend.cafe.repository.MenuRepository;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.OrderLine;

import lombok.RequiredArgsConstructor;

/**
 * 주문 줄을 카페·메뉴 데이터로 검증하고 현재 가격의 스냅샷을 만든다(카페·메뉴 정책 6.1, 6.2).
 * 여러 메뉴를 쿼리 3개(메뉴·카테고리, 그룹, 활성 옵션·그룹)로 한 번에 읽는다.
 */
@Component
@RequiredArgsConstructor
class OrderCatalog {

	private final MenuRepository menuRepository;

	private final MenuOptionGroupRepository menuOptionGroupRepository;

	private final MenuOptionRepository menuOptionRepository;

	Choices load(Collection<Long> menuIds) {
		Map<Long, Menu> menus = menuRepository.findWithCategoryByIdIn(menuIds).stream()
				.collect(Collectors.toMap(Menu::getId, Function.identity()));
		Map<Long, List<MenuOptionGroup>> groups = menuOptionGroupRepository.findByMenuIds(menuIds).stream()
				.collect(Collectors.groupingBy(group -> group.getMenu().getId()));
		Map<Long, MenuOption> options = menuOptionRepository.findActiveOptionsOfMenus(menuIds).stream()
				.collect(Collectors.toMap(MenuOption::getId, Function.identity()));
		return new Choices(menus, groups, options);
	}

	record Choices(Map<Long, Menu> menus, Map<Long, List<MenuOptionGroup>> groups, Map<Long, MenuOption> options) {

		/**
		 * 1. 메뉴가 있고 메뉴와 카테고리가 판매 중이며 모집글의 카페에 속한다.
		 * 2. 옵션이 모두 그 메뉴의 판매 중인 옵션이다(중복은 요청 단계에서 거부).
		 * 3. 그룹마다 선택 개수가 최소·최대 사이다. 활성 옵션이 없는 필수 그룹은 만족할 수 없다.
		 * 4. 새 스냅샷을 만드는 줄(newCombination)이면 현재 한 잔 가격(기본 가격 + 옵션 추가 가격)이 저장 범위(INT) 안이다.
		 *    카탈로그 오류로 넘으면 500 대신 400으로 거부한다. 기존 조합은 저장된 스냅샷 가격을 쓰므로 검사하지 않는다(P4).
		 */
		void validate(Long cafeId, OrderLine line, boolean newCombination) {
			Menu menu = menus.get(line.menuId());
			if (menu == null || !menu.isActive() || !menu.getCategory().isActive()
					|| !menu.getCategory().getCafe().getId().equals(cafeId)) {
				throw new BusinessException(ErrorCode.INVALID_MENU);
			}
			List<MenuOption> selected = line.optionIds().stream().map(options::get).toList();
			if (selected.stream().anyMatch(option -> option == null || !option.getGroup().getMenu().getId().equals(menu.getId()))) {
				throw new BusinessException(ErrorCode.INVALID_MENU_OPTION);
			}
			Map<Long, Long> counts = selected.stream()
					.collect(Collectors.groupingBy(option -> option.getGroup().getId(), Collectors.counting()));
			for (MenuOptionGroup group : groups.getOrDefault(menu.getId(), List.of())) {
				long count = counts.getOrDefault(group.getId(), 0L);
				if (count < group.getMinSelect() || count > group.getMaxSelect()) {
					throw new BusinessException(ErrorCode.INVALID_OPTION_SELECTION);
				}
			}
			if (!newCombination) {
				return;
			}
			long unitPrice = menu.getBasePrice() + selected.stream().mapToLong(MenuOption::getExtraPrice).sum();
			if (unitPrice > Integer.MAX_VALUE) {
				throw new BusinessException(ErrorCode.ORDER_PRICE_OUT_OF_RANGE);
			}
		}

		/** {@link #validate}를 통과한 줄로 현재 가격의 품목을 만든다. 옵션은 다시 읽을 때와 같은 옵션 ID 순으로 둔다. */
		OrderItem create(OrderLine line) {
			List<OrderItemOption> snapshots = line.optionIds().stream().sorted().map(options::get)
					.map(option -> new OrderItemOption(option.getId(), option.getGroup().getName(), option.getName(),
							option.getExtraPrice()))
					.toList();
			return OrderItem.create(menus.get(line.menuId()), snapshots, line.quantity());
		}

	}

}
