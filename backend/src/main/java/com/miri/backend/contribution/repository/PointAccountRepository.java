package com.miri.backend.contribution.repository;

import java.time.Instant;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.contribution.domain.PointAccount;

import jakarta.persistence.LockModeType;

public interface PointAccountRepository extends JpaRepository<PointAccount, Long> {

	/**
	 * 계정 행이 없으면 잔액 0으로 만든다. 있으면 같은 값으로 갱신하므로 기존 값을 덮어쓰지 않는다(설계 §8). 동시에 같은 회원으로
	 * 들어온 요청은 PK에서 직렬화된다. 반환 건수로 생성 여부를 판단하지 않는다(드라이버 설정에 따라 값이 달라진다).
	 */
	@Modifying
	@Query(value = """
			INSERT INTO point_account (member_id, available_points, created_at, updated_at)
			VALUES (:memberId, 0, :now, :now)
			ON DUPLICATE KEY UPDATE member_id = member_id
			""", nativeQuery = true)
	void insertIfAbsent(Long memberId, Instant now);

	/** 포인트 쓰기 잠금. 여러 계정은 회원 PK 오름차순으로 호출한다. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from PointAccount a where a.memberId = :memberId")
	Optional<PointAccount> findByIdForUpdate(Long memberId);

}
