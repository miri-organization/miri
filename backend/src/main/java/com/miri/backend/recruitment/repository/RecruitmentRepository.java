package com.miri.backend.recruitment.repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

import jakarta.persistence.LockModeType;

public interface RecruitmentRepository extends JpaRepository<Recruitment, Long> {

	/**
	 * 쓰기 트랜잭션의 첫 DB 작업으로 호출한다. MySQL의 FOR UPDATE는 조인한 행까지 잠그므로 회원과 카페를 함께 읽지 않는다.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select r from Recruitment r where r.id = :id")
	Optional<Recruitment> findByIdForUpdate(Long id);

	@Query("select r from Recruitment r join fetch r.host join fetch r.cafe where r.id = :id")
	Optional<Recruitment> findDetail(Long id);

	/**
	 * 논리 상태 OPEN이며 카페가 판매 중인 모집(R12). Slice는 size + 1건을 읽어 다음 페이지 여부만 판단한다.
	 */
	@Query("""
			select r from Recruitment r join fetch r.host join fetch r.cafe c
			where r.status = :open and r.deadlineAt > :now and c.active = true
			order by r.deadlineAt, r.id
			""")
	Slice<Recruitment> findOpen(RecruitmentStatus open, Instant now, Pageable pageable);

	/**
	 * 내 활동의 작성한 모집(ACT-01). 정렬은 Pageable로 받는다(H12). {@code idx_recruitment_host}를 쓴다.
	 */
	@Query("""
			select r from Recruitment r join fetch r.host join fetch r.cafe
			where r.host.id = :memberId and r.status in :statuses
			""")
	Slice<Recruitment> findHosted(Long memberId, Collection<RecruitmentStatus> statuses, Pageable pageable);

	/**
	 * 내 활동의 참여한 모집(ACT-02·03). 담당자인 모집은 작성한 모집에만 나온다(H10).
	 * 내 참여는 {@code idx_participation_member}로 찾는다.
	 */
	@Query("""
			select r from Recruitment r join fetch r.host join fetch r.cafe
			where r.status in :statuses and r.host.id <> :memberId
			and r.id in (select p.recruitment.id from Participation p where p.member.id = :memberId)
			""")
	Slice<Recruitment> findJoined(Long memberId, Collection<RecruitmentStatus> statuses, Pageable pageable);

	/** 작성한 모집의 저장 상태별 개수. 탭별 개수는 relation 전체 기준이다. */
	@Query("select r.status, count(r) from Recruitment r where r.host.id = :memberId group by r.status")
	List<Object[]> countHostedByStatus(Long memberId);

	/** 참여한 모집의 저장 상태별 개수. */
	@Query("""
			select r.status, count(r) from Recruitment r
			where r.host.id <> :memberId
			and r.id in (select p.recruitment.id from Participation p where p.member.id = :memberId)
			group by r.status
			""")
	List<Object[]> countJoinedByStatus(Long memberId);

	/**
	 * 논리 상태 CLOSED, PURCHASING, PURCHASE_CONFIRMED. 시간 마감된 OPEN을 포함하고 카페 판매 여부는 보지 않는다.
	 */
	@Query("""
			select r from Recruitment r join fetch r.host join fetch r.cafe
			where r.status in :progressing or (r.status = :open and r.deadlineAt <= :now)
			order by r.deadlineAt, r.id
			""")
	Slice<Recruitment> findOngoing(Collection<RecruitmentStatus> progressing, RecruitmentStatus open, Instant now,
			Pageable pageable);

}
