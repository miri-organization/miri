package com.miri.backend.contribution.repository;

import java.util.Collection;
import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.contribution.domain.PointLedger;
import com.miri.backend.contribution.domain.PointLedgerKind;

public interface PointLedgerRepository extends JpaRepository<PointLedger, Long> {

	/**
	 * 쓰기 경로의 현재 읽기(설계 §8.2). 계정 행을 잠근 뒤 호출해 그 계정의 예약과 종료 행을 {@code FOR UPDATE}로 읽는다. 기존
	 * 업무 검증이 만든 REPEATABLE READ 스냅샷보다 늦게 커밋된 종료(다른 모집 요청의 만료 반환)도 본다.
	 *
	 * <p>계정 인덱스를 강제한다. 잠기는 범위는 (계정, CAPTURE)부터 그 계정의 WELCOME 행까지라 다른 회원 원장의 간격을 잠그지
	 * 않는다. 종류 이름순으로 WELCOME이 계정 범위의 마지막이고, 이 조회 전에 계정은 항상 초기화돼 있다. 모집글 행은 읽지 않는다.
	 */
	@Query(value = """
			SELECT * FROM point_ledger FORCE INDEX (idx_point_ledger_account_expiry)
			WHERE account_member_id = :memberId AND kind IN ('CAPTURE', 'RESERVE', 'RETURN')
			FOR UPDATE
			""", nativeQuery = true)
	List<PointLedger> lockReservationsAndResolutions(Long memberId);

	/** 지갑 조회용. 같은 읽기 전용 트랜잭션의 스냅샷에서 읽는다. */
	List<PointLedger> findByAccountMemberIdAndKindIn(Long memberId, Collection<PointLedgerKind> kinds);

	/**
	 * 모집의 예약. 예약은 모집글 행을 잠근 트랜잭션에서만 생기므로, 같은 모집글 잠금 뒤의 일반 조회로 존재와 소유자가 정확하다(설계 §8.1).
	 * 종료 여부는 이 결과로 판단하지 않고 계정 잠금 뒤 {@link #lockReservationsAndResolutions}로 확인한다.
	 */
	List<PointLedger> findByRecruitmentIdAndKind(Long recruitmentId, PointLedgerKind kind);

	boolean existsByRecruitmentIdAndAccountMemberIdAndKind(Long recruitmentId, Long memberId, PointLedgerKind kind);

	boolean existsByOperationKey(String operationKey);

}
