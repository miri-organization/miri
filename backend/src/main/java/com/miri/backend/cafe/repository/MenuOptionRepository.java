package com.miri.backend.cafe.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.cafe.domain.MenuOption;

public interface MenuOptionRepository extends JpaRepository<MenuOption, Long> {

	/**
	 * 메뉴의 활성 옵션을 그룹과 함께 한 번에 조회한다. 활성 옵션이 없는 그룹은 결과에 나오지 않는다.
	 */
	@Query("""
			select o from MenuOption o
			join fetch o.group g
			where g.menu.id = :menuId and o.active = true
			order by g.displayOrder, g.id, o.displayOrder, o.id
			""")
	List<MenuOption> findActiveOptionsOfMenu(Long menuId);

	/** 주문 검증용. 여러 메뉴의 활성 옵션을 그룹과 함께 한 번에 조회한다. */
	@Query("select o from MenuOption o join fetch o.group g where g.menu.id in :menuIds and o.active = true")
	List<MenuOption> findActiveOptionsOfMenus(Collection<Long> menuIds);

}
