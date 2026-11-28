package com.miri.backend.cafe.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.cafe.domain.Menu;

public interface MenuRepository extends JpaRepository<Menu, Long> {

	/**
	 * 지점의 활성 메뉴를 카테고리와 함께 한 번에 조회한다. 카페 활성 여부는 호출하는 쪽이 먼저 확인한다.
	 */
	@Query("""
			select m from Menu m
			join fetch m.category c
			where c.cafe.id = :cafeId and c.active = true and m.active = true
			order by c.displayOrder, c.id, m.displayOrder, m.id
			""")
	List<Menu> findActiveMenusOfCafe(Long cafeId);

	/**
	 * 메뉴, 카테고리, 카페가 모두 활성일 때만 조회한다.
	 */
	@Query("""
			select m from Menu m
			join fetch m.category c
			join fetch c.cafe f
			where m.id = :menuId and m.active = true and c.active = true and f.active = true
			""")
	Optional<Menu> findActiveMenu(Long menuId);

	/** 주문 검증용. 비활성 메뉴도 조회해 서비스가 판매 여부와 지점을 판단한다. */
	@Query("select m from Menu m join fetch m.category where m.id in :menuIds")
	List<Menu> findWithCategoryByIdIn(Collection<Long> menuIds);

}
