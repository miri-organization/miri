package com.miri.backend.activity.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import com.miri.backend.payment.domain.Settlement;

/**
 * 픽업 실적 집계용 읽기 쿼리(Task 10-2). 별도 실적 테이블 없이 정산 몫의 최초 수령 시각({@code received_at})으로 센다.
 *
 * <p>정산 몫은 구매 확정 때 요청 금액이 양수인 결제 참여자에게만 생기므로 미결제·0원·전량 미구매·구매 제외는 행이 없다.
 * 수령 시각은 A7에서 처음 한 번만 기록되므로 중복 확인이 건수를 늘리지 않고, 정산·환불 상태나 모집 완료와 무관하다.
 * 담당자에게는 결제가 없어 정산 몫이 생기지 않지만, 자기 거래를 세지 않도록 결제 회원과 담당자가 같은 행은 제외한다.
 */
public interface PickupStatsRepository extends Repository<Settlement, Long> {

	/** 담당자로서 제공한 픽업. {@code idx_recruitment_host} → {@code idx_payment_recruitment_status} → {@code uk_settlement_payment}. */
	@Query("""
			select count(s) from Settlement s join s.payment p join p.recruitment r
			where r.host.id = :memberId and p.member.id <> :memberId and s.receivedAt is not null""")
	long countProvided(@Param("memberId") Long memberId);

	/** 참여자로서 받은 픽업. {@code idx_payment_member} → {@code uk_settlement_payment}. */
	@Query("""
			select count(s) from Settlement s join s.payment p join p.recruitment r
			where p.member.id = :memberId and r.host.id <> :memberId and s.receivedAt is not null""")
	long countReceived(@Param("memberId") Long memberId);

}
