package com.miri.backend.contribution;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 기여 포인트·픽업 실적·거래 신고 테스트의 공통 흐름과 원장 조회. 메뉴 101(크로플, 3,000원)만 쓴다. 결제 키는 회원·모집별로 다르다(PG 결제 키 유일).
 */
public record PointScenario(JdbcTemplate jdbcTemplate, SharedClock clock, RecruitmentService recruitmentService,
		ParticipationService participationService, PaymentService paymentService, PurchaseService purchaseService) {

	public static final int PRICE = 3000;

	/** 지금부터 30분 뒤 마감하는 결제 필수 모집(테스트는 결제 활성화 설정이다). */
	public long recruitment(long hostId) {
		OffsetDateTime deadline = OffsetDateTime.ofInstant(clock.instant().plus(Duration.ofMinutes(30)),
				ZoneOffset.ofHours(9));
		return recruitmentService.create(hostId, new RecruitmentRequest("결제 모집", 1L, "장소", deadline,
				deadline.plusMinutes(30), 30)).recruitmentId();
	}

	/** 결제 필수가 아닌 모집. 결제 비활성 시절 모집과 같다. */
	public long freeRecruitment(long hostId) {
		long id = recruitment(hostId);
		jdbcTemplate.update("UPDATE recruitment SET payment_required = FALSE WHERE id = ?", id);
		return id;
	}

	public void order(long memberId, long recruitmentId) {
		order(memberId, recruitmentId, 1);
	}

	public void order(long memberId, long recruitmentId, int quantity) {
		participationService.replaceMyOrder(memberId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), quantity))));
	}

	public static String paymentKey(long memberId, long recruitmentId) {
		return "tgen_" + memberId + "_" + recruitmentId;
	}

	public void pay(long memberId, long recruitmentId) {
		pay(memberId, recruitmentId, paymentKey(memberId, recruitmentId));
	}

	/** 같은 참여자가 결제를 취소하고 다시 결제할 때는 다른 결제 키를 쓴다. */
	public void pay(long memberId, long recruitmentId, String paymentKey) {
		int amount = jdbcTemplate.queryForObject("""
				SELECT SUM(i.unit_price * i.quantity) FROM order_item i JOIN participation p ON p.id = i.participation_id
				WHERE p.recruitment_id = ? AND p.member_id = ?""", Integer.class, recruitmentId, memberId);
		String orderId = paymentService.prepare(memberId, recruitmentId).orderId();
		paymentService.confirm(memberId, recruitmentId, orderId, paymentKey, amount);
	}

	public void startPurchase(long hostId, long recruitmentId) {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	/**
	 * 구매 시작부터 확정까지. 금액이 {@code null}이면 전량 미구매, 0이면 전량 구매 후 0원, 양수면 전량 구매 후 그 금액이다. 목록에 없는
	 * 구매 대상은 정상 구매(일괄 반영)와 자동 금액 규칙을 따른다.
	 */
	public void confirmPurchase(long hostId, long recruitmentId, Map<Long, Integer> amounts) {
		startPurchase(hostId, recruitmentId);
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		amounts.forEach((member, amount) -> {
			if (amount == null) {
				purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
						List.of(new PurchaseItemsRequest.Item(orderItemId(member, recruitmentId), 0, "품절"))));
			}
			else {
				purchaseService.saveAmounts(hostId, recruitmentId, new PurchaseAmountsRequest(
						List.of(new PurchaseAmountsRequest.Item(participationId(member, recruitmentId), amount))));
			}
		});
		purchaseService.confirm(hostId, recruitmentId);
	}

	public long participationId(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	public long orderItemId(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForObject("SELECT id FROM order_item WHERE participation_id = ?", Long.class,
				participationId(memberId, recruitmentId));
	}

	/** 회원의 원장 종류(사유) 목록, 기록 순. 예: {@code [WELCOME, RESERVE, RETURN:WITHDRAWN]}. */
	public List<String> ledger(long memberId) {
		return jdbcTemplate.queryForList("""
				SELECT CASE WHEN reason IS NULL THEN kind ELSE CONCAT(kind, ':', reason) END
				FROM point_ledger WHERE account_member_id = ? ORDER BY id""", String.class, memberId);
	}

	/** 모집의 예약에 대한 종료 행(종류:사유). 예약이 없거나 열려 있으면 빈 목록이다. */
	public List<String> resolutions(long memberId, long recruitmentId) {
		return jdbcTemplate.queryForList("""
				SELECT CASE WHEN x.reason IS NULL THEN x.kind ELSE CONCAT(x.kind, ':', x.reason) END
				FROM point_ledger x JOIN point_ledger r ON r.id = x.source_reserve_id
				WHERE r.account_member_id = ? AND r.recruitment_id = ? AND x.kind IN ('CAPTURE', 'RETURN')
				ORDER BY x.id""", String.class, memberId, recruitmentId);
	}

	public long storedBalance(long memberId) {
		return jdbcTemplate.queryForObject("SELECT available_points FROM point_account WHERE member_id = ?",
				Long.class, memberId);
	}

	public int count(String table) {
		return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
	}

	/** 포인트 테이블 전체 내용. 조회 API가 아무것도 바꾸지 않는지 비교한다. */
	public List<Map<String, Object>> pointRows() {
		List<Map<String, Object>> rows = new java.util.ArrayList<>(
				jdbcTemplate.queryForList("SELECT * FROM point_account ORDER BY member_id"));
		rows.addAll(jdbcTemplate.queryForList("SELECT * FROM point_ledger ORDER BY id"));
		return rows;
	}

	/**
	 * 원장 불변식(설계 §8.3).
	 * <ul>
	 * <li>저장 잔액 = 그 계정 원장 delta 합계, 음수 없음, 계정당 초기 지급 한 번</li>
	 * <li>종료(CAPTURE·RETURN) 행은 같은 계정의 예약을 가리키고 예약당 하나(작업 키)</li>
	 * <li>적립(EARN)은 확정된 예약당 하나이며 그 모집 담당자의 계정, 확정마다 적립이 있다</li>
	 * <li>저장 잔액 합계 + 미종결 예약 수 = 초기 지급 합계(확정 −1과 적립 +1이 상쇄)</li>
	 * </ul>
	 */
	public void assertLedgerInvariants() {
		assertThat(jdbcTemplate.queryForList("""
				SELECT a.member_id FROM point_account a
				WHERE a.available_points <> (SELECT COALESCE(SUM(l.delta), 0) FROM point_ledger l
				                             WHERE l.account_member_id = a.member_id)
				   OR a.available_points < 0
				   OR (SELECT COUNT(*) FROM point_ledger l WHERE l.account_member_id = a.member_id
				       AND l.kind = 'WELCOME') <> 1""")).as("계정 잔액 = 원장 합계, 초기 지급 1회").isEmpty();
		assertThat(jdbcTemplate.queryForList("""
				SELECT x.id FROM point_ledger x JOIN point_ledger r ON r.id = x.source_reserve_id
				WHERE x.kind IN ('CAPTURE', 'RETURN') AND (r.kind <> 'RESERVE' OR r.account_member_id <> x.account_member_id)
				""")).as("종료 행의 원본 예약").isEmpty();
		assertThat(jdbcTemplate.queryForList("""
				SELECT r.id FROM point_ledger r WHERE r.kind = 'RESERVE'
				AND (SELECT COUNT(*) FROM point_ledger x WHERE x.source_reserve_id = r.id
				     AND x.kind IN ('CAPTURE', 'RETURN')) > 1""")).as("예약당 종료 1회").isEmpty();
		assertThat(jdbcTemplate.queryForList("""
				SELECT r.id FROM point_ledger r JOIN recruitment rc ON rc.id = r.recruitment_id
				WHERE r.kind = 'RESERVE'
				AND ((SELECT COUNT(*) FROM point_ledger c WHERE c.source_reserve_id = r.id AND c.kind = 'CAPTURE')
				     <> (SELECT COUNT(*) FROM point_ledger e WHERE e.source_reserve_id = r.id AND e.kind = 'EARN')
				  OR EXISTS (SELECT 1 FROM point_ledger e WHERE e.source_reserve_id = r.id AND e.kind = 'EARN'
				             AND e.account_member_id <> rc.host_id))""")).as("확정 = 담당자 적립").isEmpty();
		Long stored = jdbcTemplate.queryForObject("SELECT COALESCE(SUM(available_points), 0) FROM point_account",
				Long.class);
		Long open = jdbcTemplate.queryForObject("""
				SELECT COUNT(*) FROM point_ledger r WHERE r.kind = 'RESERVE' AND NOT EXISTS (
				  SELECT 1 FROM point_ledger x WHERE x.source_reserve_id = r.id AND x.kind IN ('CAPTURE', 'RETURN'))""",
				Long.class);
		Long welcomed = jdbcTemplate.queryForObject(
				"SELECT COALESCE(SUM(delta), 0) FROM point_ledger WHERE kind = 'WELCOME'", Long.class);
		assertThat(stored + open).as("저장 잔액 합계 + 미종결 예약 = 초기 지급 합계").isEqualTo(welcomed);
	}

}
