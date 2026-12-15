package com.miri.backend.receipt.comparison;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogGroup;
import com.miri.backend.receipt.comparison.CatalogMenu.CatalogOption;

/**
 * 모집 카페의 카탈로그와 마감 주문 스냅샷으로 만든 후보 색인. 추출 줄을 직접 받지 않고, 비교기가 줄에서 뽑은 근거
 * ({@link Token})만 받는다.
 *
 * <p>온도와 사이즈는 카탈로그 정책 5.1의 옵션 그룹 {@code 온도}(HOT·ICE)와 {@code 사이즈}로 표현된다. 메뉴·옵션 이름은
 * 현재 카탈로그 이름과 주문 시점 스냅샷 이름을 모두 쓴다. 따라서 주문 뒤 이름이 바뀐 역사적 조합도 주문 스냅샷으로
 * 식별한다. 실데이터에서 온도별로 나눈 메뉴({@code 카페 아메리카노 (ICE)})는 고정 온도 하나만 가진 경우에 한해 괄호 앞
 * 이름으로도 찾는다(실데이터 등록 문서 2장의 명명 규칙).
 */
final class CandidateIndex {

	static final String TEMPERATURE_GROUP = ReceiptText.comparable("온도");

	static final String SIZE_GROUP = ReceiptText.comparable("사이즈");

	/** 한 메뉴에서 열거할 최대 판매 조합 수. 넘으면 후보가 많다고만 판단한다. */
	static final int MAX_COMBINATIONS_PER_MENU = 1024;

	private static final int MAX_GROUP_OPTIONS = 16;

	private final Map<Long, CatalogMenu> menus = new LinkedHashMap<>();

	private final Map<Long, OptionPlace> optionPlaces = new HashMap<>();

	private final Map<OrderCombination, OrderedCombination> ordered;

	private final Map<String, Pattern> optionPrefixes = new LinkedHashMap<>();

	private final Map<Long, Set<String>> menuNames = new HashMap<>();

	private final Map<Long, Set<OptionName>> optionNames = new HashMap<>();

	private final Set<Token> catalogVariants = new LinkedHashSet<>();

	private final Map<Long, Set<Token>> historicalVariants = new HashMap<>();

	CandidateIndex(ComparisonInput input) {
		for (CatalogMenu menu : input.catalog()) {
			if (menu.cafeId() != input.cafeId()) {
				continue;
			}
			menus.put(menu.menuId(), menu);
			addMenuName(menu.menuId(), menu.name());
			for (CatalogGroup group : menu.groups()) {
				for (CatalogOption option : group.options()) {
					optionPlaces.put(option.optionId(), new OptionPlace(menu, group, option));
					addOptionName(option.optionId(), group.name(), option.name());
					addVariant(catalogVariants, group.name(), option.name());
				}
			}
		}
		Map<OrderCombination, OrderedCombination> aggregated = new HashMap<>();
		input.orderedItems().stream().sorted(Comparator.comparingLong(OrderedItem::orderItemId)).forEach(item -> {
			addMenuName(item.combination().menuId(), item.menuName());
			item.options().forEach(label -> {
				addOptionName(label.optionId(), label.groupName(), label.optionName());
				Set<Token> variants = historicalVariants.computeIfAbsent(item.combination().menuId(),
						id -> new LinkedHashSet<>());
				addVariant(variants, label.groupName(), label.optionName());
			});
			aggregated.merge(item.combination(), OrderedCombination.first(item), OrderedCombination::add);
		});
		optionNames.values().stream().flatMap(Set::stream)
			.filter(name -> !name.group().equals(TEMPERATURE_GROUP) && !name.group().equals(SIZE_GROUP))
			.map(OptionName::name).distinct().sorted(Comparator.comparingInt(String::length).reversed())
			.forEach(value -> optionPrefixes.put(value, ReceiptText.token(value)));
		ordered = new LinkedHashMap<>();
		aggregated.values().stream().sorted(Comparator.comparing(OrderedCombination::key))
			.forEach(combination -> ordered.put(combination.combination(), combination));
	}

	/** 기본 인쇄 표기가 실제 선택지나 메뉴(주문 당시 명칭 포함)이면 무시할 수 없다. */
	boolean hasLabel(String label) {
		String value = ReceiptText.comparable(label);
		return !menusNamed(value).isEmpty() || optionNames.values().stream().flatMap(Set::stream)
			.anyMatch(option -> option.name().equals(value));
	}

	@Nullable String optionAtStart(String body) {
		return optionPrefixes.entrySet().stream().filter(e -> e.getValue().matcher(body).lookingAt())
			.map(Map.Entry::getKey).findFirst().orElse(null);
	}

	/**
	 * 빽다방 R10·R15 및 메가 R11·R18·R19 양식에서만 미인쇄된 샷/시럽 선택지를 제외한다. 카탈로그에 새로운 그룹이 생기거나,
	 * 같은 온도 주문 중 옵션을 더 주문한 조합이 있으면 기존 후보를 유지한다.
	 */
	Universe printedSelection(Set<Long> menuIds, List<Token> tokens, Universe universe, ReceiptLayout layout) {
		if (menuIds.size() != 1 || universe.overflow()) {
			return universe;
		}
		CatalogMenu menu = menus.get(menuIds.iterator().next());
		if (menu == null || !menu.name().equals("아메리카노") || menu.groups().stream()
			.anyMatch(group -> !knownGroup(group, layout))) {
			return universe;
		}
		Set<OrderCombination> candidates = new LinkedHashSet<>(universe.combinations());
		candidates.retainAll(orderedOf(menuIds));
		if (candidates.size() != 1) {
			return universe;
		}
		// 필수 선택지는 원래의 근거 검사를 통과해야 한다. 주문 자체로 옵션을 추측하지 않는다.
		Set<OrderCombination> evidenced = new LinkedHashSet<>();
		for (OrderCombination combination : universe.combinations()) {
			if (covered(combination, tokens) && sellable(combination)) {
				evidenced.add(combination);
			}
		}
		return evidenced.equals(candidates) ? new Universe(evidenced, false) : universe;
	}

	private static boolean knownGroup(CatalogGroup group, ReceiptLayout layout) {
		if (layout == ReceiptLayout.MEGA && group.name().equals("시럽 추가")) {
			return group.minSelect() == 0 && group.maxSelect() == 2 && group.options().stream()
				.allMatch(option -> Set.of("시럽 추가", "라이트바닐라시럽 추가").contains(option.name()));
		}
		if (group.maxSelect() != 1) {
			return false;
		}
		return switch (group.name()) {
			case "온도" -> group.minSelect() == 1;
			case "샷 추가" -> group.minSelect() == 0 && group.options().stream()
				.allMatch(option -> Set.of("샷 추가", "2샷 추가").contains(option.name()));
			case "시럽 추가" -> group.minSelect() == 0 && group.options().stream()
				.allMatch(option -> option.name().equals("시럽 추가"));
			default -> false;
		};
	}

	/** 연결 키 오름차순의 주문 조합. */
	List<OrderedCombination> orderedCombinations() {
		return List.copyOf(ordered.values());
	}

	boolean isOrdered(OrderCombination combination) {
		return ordered.containsKey(combination);
	}

	/** 비교 형태의 이름이 현재 메뉴명이나 주문 시점 메뉴명과 같은 메뉴 ID. */
	Set<Long> menusNamed(String comparableName) {
		Set<Long> found = new TreeSet<>();
		menuNames.forEach((menuId, names) -> {
			if (names.contains(comparableName)) {
				found.add(menuId);
			}
		});
		return found;
	}

	/** 메뉴명을 품은 이 카페의 옵션 이름({@code 유자차} → {@code 유자차 시럽}). 그 옵션 표기 안의 메뉴명은 품목 출현이 아니다. */
	List<String> optionNamesContaining(String menuName) {
		String name = ReceiptText.comparable(menuName);
		return optionNames.values().stream().flatMap(Set::stream).map(OptionName::name)
			.filter(option -> option.length() > name.length() && option.contains(name)).distinct().toList();
	}

	/** 이 메뉴들의 이름이 아닌 다른 메뉴의 이름(현재·주문 시점). 한 줄의 추가 표기에 다른 품목이 섞였는지 확인한다. */
	List<String> otherMenuNames(Set<Long> menuIds) {
		Set<String> own = new HashSet<>();
		menuIds.forEach(id -> own.addAll(menuNames.getOrDefault(id, Set.of())));
		return menuNames.entrySet().stream().filter(entry -> !menuIds.contains(entry.getKey()))
			.flatMap(entry -> entry.getValue().stream()).filter(name -> !own.contains(name)).distinct().toList();
	}

	/** 다른 메뉴의 더 긴 표기가 원문에 있으면 그 안의 짧은 이름은 식별 근거가 아니다. */
	boolean hasLongerMenuName(String raw, String name, Set<Long> menuIds) {
		String proposed = ReceiptText.comparable(name);
		return menuNames.entrySet().stream().filter(entry -> !menuIds.contains(entry.getKey()))
			.flatMap(entry -> entry.getValue().stream())
			.anyMatch(other -> other.length() > proposed.length() && other.contains(proposed)
					&& ReceiptText.contains(raw, other));
	}

	boolean hasOptionEvidence(Set<Long> menuIds, String raw, List<String> options) {
		List<String> names = optionPlaces.values().stream().filter(place -> menuIds.contains(place.menu().menuId()))
			.map(place -> ReceiptText.comparable(place.option().name())).distinct().toList();
		for (String option : options) {
			String value = ReceiptText.comparable(option);
			List<String> overlapping = names.stream()
				.filter(other -> other.length() > value.length() && other.contains(value)).toList();
			if (value.isEmpty() || !ReceiptText.containsOutside(raw, value, overlapping)) {
				return false;
			}
		}
		return true;
	}

	/**
	 * 원문에 독립적으로 표기되고 취소 표시가 붙지 않은 이 카페의 일반 옵션(온도·사이즈 그룹 제외). 모델이 보고하지 않은
	 * 옵션과 다른 메뉴에 소속된 옵션도 찾는다. 조합과의 모순 확인에만 쓰고 조합 후보를 넓히는 데 쓰지 않는다.
	 */
	List<Token> printedOptions(String raw) {
		Set<String> names = optionPrefixes.keySet();
		List<Token> printed = new ArrayList<>();
		for (String name : names) {
			List<String> overlapping = names.stream()
				.filter(other -> other.length() > name.length() && other.contains(name)).toList();
			if (ReceiptText.containsOutside(raw, name, overlapping)) {
				printed.add(new Token(Token.Type.OPTION, name));
			}
		}
		return printed;
	}

	/** 모델이 준 온도·사이즈를 검증하거나, 유일 선택지와 모순되는 원문 표기를 찾는다. */
	Set<Token> observedVariants(Set<Long> menuIds, String raw, String verifiedMenuName) {
		Set<Token> variants = new LinkedHashSet<>();
		String menuName = ReceiptText.comparable(verifiedMenuName);
		for (String temperature : List.of("hot", "ice")) {
			if (ReceiptText.contains(raw, temperature) || menuName.endsWith("(" + temperature + ")")) {
				variants.add(Token.of(Token.Type.TEMPERATURE, temperature));
			}
		}
		// 같은 지점의 표기 사전은 모순 확인에만 쓰고, 다른 메뉴의 옵션은 조합 후보에 넣지 않는다.
		catalogVariants.stream().filter(token -> ReceiptText.contains(raw, token.value())).forEach(variants::add);
		menuIds.stream().flatMap(id -> historicalVariants.getOrDefault(id, Set.of()).stream())
			.filter(token -> ReceiptText.contains(raw, token.value())).forEach(variants::add);
		return variants;
	}

	private static void addVariant(Set<Token> variants, String group, String value) {
		String groupName = ReceiptText.comparable(group);
		if (groupName.equals(TEMPERATURE_GROUP)) {
			variants.add(Token.of(Token.Type.TEMPERATURE, value));
		}
		else if (groupName.equals(SIZE_GROUP)) {
			variants.add(Token.of(Token.Type.SIZE, value));
		}
	}

	Set<OrderCombination> orderedOf(Set<Long> menuIds) {
		Set<OrderCombination> found = new LinkedHashSet<>();
		ordered.keySet().stream().filter(combination -> menuIds.contains(combination.menuId())).forEach(found::add);
		return found;
	}

	/**
	 * 근거와 모순되지 않는 조합 전체. 주문 조합(스냅샷 기준)과, 같은 메뉴의 카탈로그 조합(판매 중단 포함, 그룹 선택 개수
	 * 규칙 준수)을 합친다. 카탈로그 조합이 상한을 넘으면 {@code overflow}이며 그 메뉴의 주문 조합만 정확히 판정한다.
	 */
	Universe universe(Set<Long> menuIds, List<Token> tokens) {
		Set<OrderCombination> combinations = new LinkedHashSet<>();
		for (OrderCombination combination : orderedOf(menuIds)) {
			if (consistent(combination, tokens)) {
				combinations.add(combination);
			}
		}
		boolean overflow = false;
		for (Long menuId : menuIds) {
			CatalogMenu menu = menus.get(menuId);
			if (menu == null) {
				continue;
			}
			List<List<Long>> selections = enumerate(menu);
			if (selections == null) {
				overflow = true;
				continue;
			}
			for (List<Long> optionIds : selections) {
				OrderCombination combination = OrderCombination.of(menuId, optionIds);
				if (consistent(combination, tokens)) {
					combinations.add(combination);
				}
			}
		}
		return new Universe(combinations, overflow);
	}

	/** 모든 근거가 조합의 옵션 중 하나를 가리킨다. 가리키는 옵션이 없는 근거(미등록 옵션 등)가 있으면 모순이다. */
	boolean consistent(OrderCombination combination, List<Token> tokens) {
		return tokens.stream()
			.allMatch(token -> combination.optionIds().stream().anyMatch(optionId -> token.matches(this, optionId)));
	}

	/**
	 * 조합의 옵션마다 근거가 있거나, 카탈로그상 고를 수 있는 옵션이 그것 하나뿐인 필수 그룹에 속한다. 기본값으로
	 * 채우지 않는다. 주문 시점 이후 카탈로그에서 빠진 옵션은 근거가 있어야 한다.
	 */
	boolean covered(OrderCombination combination, List<Token> tokens) {
		for (Long optionId : combination.optionIds()) {
			boolean evidenced = tokens.stream().anyMatch(token -> token.matches(this, optionId));
			OptionPlace place = optionPlaces.get(optionId);
			boolean forced = place != null && place.menu().menuId() == combination.menuId()
					&& place.group().minSelect() >= 1 && place.group().options().size() == 1;
			if (!evidenced && !forced) {
				return false;
			}
		}
		return true;
	}

	/** 현재 판매 중인 메뉴·옵션으로 그룹 선택 개수 규칙을 만족하는 조합(참여·주문의 서버 검증과 같은 규칙). */
	boolean sellable(OrderCombination combination) {
		CatalogMenu menu = menus.get(combination.menuId());
		if (menu == null || !menu.active()) {
			return false;
		}
		Map<Long, Integer> counts = new HashMap<>();
		for (Long optionId : combination.optionIds()) {
			OptionPlace place = optionPlaces.get(optionId);
			if (place == null || place.menu() != menu || !place.option().active()) {
				return false;
			}
			counts.merge(place.group().groupId(), 1, Integer::sum);
		}
		return menu.groups().stream().allMatch(group -> {
			int count = counts.getOrDefault(group.groupId(), 0);
			return count >= group.minSelect() && count <= group.maxSelect();
		});
	}

	/** 추가 조합의 카탈로그 표시 정보. {@link #sellable} 통과를 전제로 한다. */
	String catalogMenuName(OrderCombination combination) {
		return menus.get(combination.menuId()).name();
	}

	List<OptionLabel> catalogLabels(OrderCombination combination) {
		return combination.optionIds().stream().map(optionPlaces::get)
			.map(place -> new OptionLabel(place.option().optionId(), place.group().name(), place.option().name()))
			.toList();
	}

	OrderedCombination ordered(OrderCombination combination) {
		return ordered.get(combination);
	}

	private boolean optionNamed(long optionId, String comparableName, String comparableGroup) {
		return optionNames.getOrDefault(optionId, Set.of()).stream().anyMatch(name ->
				name.name().equals(comparableName) && (comparableGroup == null || name.group().equals(comparableGroup)));
	}

	private void addMenuName(long menuId, String name) {
		Set<String> names = menuNames.computeIfAbsent(menuId, id -> new HashSet<>());
		String comparable = ReceiptText.comparable(name);
		names.add(comparable);
		String base = splitBaseName(menuId, comparable);
		if (base != null) {
			names.add(base);
		}
	}

	/** {@code 이름(hot)}·{@code 이름(ice)}이고 메뉴의 온도 그룹이 그 온도 하나뿐이면 괄호 앞 이름. */
	private String splitBaseName(long menuId, String comparableName) {
		CatalogMenu menu = menus.get(menuId);
		if (menu == null) {
			return null;
		}
		for (String temperature : List.of("hot", "ice")) {
			String suffix = "(" + temperature + ")";
			if (comparableName.endsWith(suffix) && comparableName.length() > suffix.length()
					&& fixedTemperature(menu, temperature)) {
				return comparableName.substring(0, comparableName.length() - suffix.length());
			}
		}
		return null;
	}

	private static boolean fixedTemperature(CatalogMenu menu, String temperature) {
		return menu.groups().stream()
			.filter(group -> ReceiptText.comparable(group.name()).equals(TEMPERATURE_GROUP))
			.anyMatch(group -> group.options().size() == 1
					&& ReceiptText.comparable(group.options().get(0).name()).equals(temperature));
	}

	private void addOptionName(long optionId, String groupName, String optionName) {
		optionNames.computeIfAbsent(optionId, id -> new HashSet<>())
			.add(new OptionName(ReceiptText.comparable(groupName), ReceiptText.comparable(optionName)));
	}

	/** 그룹마다 선택 개수 범위의 모든 부분집합을 곱한 조합. 판매 중단 옵션도 포함한다. 상한을 넘으면 null. */
	private static List<List<Long>> enumerate(CatalogMenu menu) {
		List<List<List<Long>>> perGroup = new ArrayList<>();
		long total = 1;
		for (CatalogGroup group : menu.groups()) {
			if (group.options().size() > MAX_GROUP_OPTIONS) {
				return null;
			}
			List<List<Long>> subsets = subsets(group);
			total *= subsets.size();
			if (total > MAX_COMBINATIONS_PER_MENU) {
				return null;
			}
			perGroup.add(subsets);
		}
		List<List<Long>> combinations = new ArrayList<>();
		combinations.add(List.of());
		for (List<List<Long>> subsets : perGroup) {
			List<List<Long>> next = new ArrayList<>();
			for (List<Long> prefix : combinations) {
				for (List<Long> subset : subsets) {
					List<Long> joined = new ArrayList<>(prefix);
					joined.addAll(subset);
					next.add(joined);
				}
			}
			combinations = next;
		}
		return combinations;
	}

	private static List<List<Long>> subsets(CatalogGroup group) {
		List<CatalogOption> options = group.options();
		List<List<Long>> subsets = new ArrayList<>();
		for (int mask = 0; mask < (1 << options.size()); mask++) {
			int size = Integer.bitCount(mask);
			if (size < group.minSelect() || size > group.maxSelect()) {
				continue;
			}
			List<Long> subset = new ArrayList<>(size);
			for (int i = 0; i < options.size(); i++) {
				if ((mask & (1 << i)) != 0) {
					subset.add(options.get(i).optionId());
				}
			}
			subsets.add(subset);
		}
		return subsets;
	}

	/** 줄에서 뽑은 식별 근거. 값은 비교 형태다. 온도·사이즈는 해당 그룹의 옵션만 가리킨다. */
	record Token(Type type, String value) {

		static Token of(Type type, String raw) {
			return new Token(type, ReceiptText.comparable(raw));
		}

		boolean matches(CandidateIndex index, long optionId) {
			return switch (type) {
				case TEMPERATURE -> index.optionNamed(optionId, value, TEMPERATURE_GROUP);
				case SIZE -> index.optionNamed(optionId, value, SIZE_GROUP);
				case OPTION -> index.optionNamed(optionId, value, null);
			};
		}

		enum Type {

			TEMPERATURE,

			SIZE,

			OPTION

		}

	}

	record Universe(Set<OrderCombination> combinations, boolean overflow) {
	}

	/** 같은 조합의 주문 합계와 최초 주문 스냅샷(가장 작은 주문 품목 ID). */
	record OrderedCombination(OrderCombination combination, TargetKey key, String menuName,
			List<OptionLabel> labels, long quantity) {

		static OrderedCombination first(OrderedItem item) {
			return new OrderedCombination(item.combination(), TargetKey.of(item.combination()), item.menuName(),
					item.options(), item.quantity());
		}

		OrderedCombination add(OrderedCombination later) {
			return new OrderedCombination(combination, key, menuName, labels, Math.addExact(quantity, later.quantity));
		}

	}

	private record OptionName(String group, String name) {
	}

	private record OptionPlace(CatalogMenu menu, CatalogGroup group, CatalogOption option) {
	}

}
