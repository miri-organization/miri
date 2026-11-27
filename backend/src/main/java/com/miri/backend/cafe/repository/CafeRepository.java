package com.miri.backend.cafe.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.miri.backend.cafe.domain.Cafe;

public interface CafeRepository extends JpaRepository<Cafe, Long> {

	List<Cafe> findByActiveTrueOrderByDisplayOrderAscIdAsc();

	Optional<Cafe> findByIdAndActiveTrue(Long id);

}
