package com.miri.backend.cafe.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.cafe.domain.MenuOptionGroup;

public interface MenuOptionGroupRepository extends JpaRepository<MenuOptionGroup, Long> {

	/** 주문 검증용. 활성 옵션이 없는 그룹도 포함해야 필수 그룹 누락을 판단할 수 있다. */
	@Query("select g from MenuOptionGroup g where g.menu.id in :menuIds")
	List<MenuOptionGroup> findByMenuIds(Collection<Long> menuIds);

}
