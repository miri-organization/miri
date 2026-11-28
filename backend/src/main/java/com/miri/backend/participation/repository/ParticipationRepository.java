package com.miri.backend.participation.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.miri.backend.participation.domain.Participation;

public interface ParticipationRepository extends JpaRepository<Participation, Long> {

	/**
	 * 모집글 행을 잠근 뒤에 호출한다. 잠금이 트랜잭션의 첫 조회이므로 이 조회는 잠금 이후의 최신 커밋을 본다.
	 * 품목의 옵션은 배치 로딩한다.
	 */
	@Query("""
			select distinct p from Participation p left join fetch p.items
			where p.recruitment.id = :recruitmentId and p.member.id = :memberId
			""")
	Optional<Participation> findWithItems(Long recruitmentId, Long memberId);

	/**
	 * 담당자의 주문 취합용. 참여자 닉네임과 품목을 한 번에 읽고 옵션은 배치 로딩한다. 참여자 수와 관계없이 쿼리 수가 같다.
	 */
	@Query("""
			select distinct p from Participation p join fetch p.member left join fetch p.items i
			where p.recruitment.id = :recruitmentId
			order by p.id, i.id
			""")
	List<Participation> findAllWithMemberAndItems(Long recruitmentId);

	boolean existsByRecruitmentIdAndMemberId(Long recruitmentId, Long memberId);

	/** 실제 구매 수량이 1 이상으로 기록된 품목이 있는지. PURCHASING 취소를 막는다(BP-07, PUR-19). */
	@Query("""
			select count(i) > 0 from OrderItem i
			where i.participation.recruitment.id = :recruitmentId and i.actualQuantity >= 1
			""")
	boolean existsPurchasedItem(Long recruitmentId);

	/** 모집별 내 주문 품목 수량의 합(내 활동의 myQuantity). 참여가 없는 모집은 결과에 없다. */
	@Query("""
			select p.recruitment.id, sum(i.quantity) from Participation p join p.items i
			where p.member.id = :memberId and p.recruitment.id in :recruitmentIds
			group by p.recruitment.id
			""")
	List<Object[]> sumMyQuantities(Long memberId, Collection<Long> recruitmentIds);

	/** 모집별 담당자 외 참여자의 실제 구매 수량 합. 0이면 전달할 음료가 없다(BP-16). 확정·완료 모집에만 쓴다. */
	@Query("""
			select p.recruitment.id, coalesce(sum(i.actualQuantity), 0) from Participation p join p.items i
			where p.recruitment.id in :recruitmentIds and p.member.id <> p.recruitment.host.id
			group by p.recruitment.id
			""")
	List<Object[]> sumActualQuantitiesOfOthers(Collection<Long> recruitmentIds);

	/** 담당자를 제외한 참여자가 있는지. 담당자 본인 주문만 있으면 다른 참여자가 없는 것으로 본다(BP-06). */
	boolean existsByRecruitmentIdAndMemberIdNot(Long recruitmentId, Long hostId);

}
