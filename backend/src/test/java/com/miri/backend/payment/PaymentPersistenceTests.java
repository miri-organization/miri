package com.miri.backend.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.config.JpaConfig;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentCancelStatus;
import com.miri.backend.payment.domain.PaymentProvider;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.repository.PaymentCancelRepository;
import com.miri.backend.payment.repository.PaymentRepository;
import com.miri.backend.payment.repository.SettlementRepository;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import jakarta.persistence.EntityManager;

/**
 * 결제 엔티티가 V9 스키마와 맞는지(ddl-auto validate 포함), 도메인 판정이 DB 생성 컬럼과 같은지 확인한다.
 */
@DataJpaTest
@Import({ TestcontainersConfiguration.class, JpaConfig.class })
class PaymentPersistenceTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:10:00Z");

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private PaymentRepository paymentRepository;

	@Autowired
	private PaymentCancelRepository paymentCancelRepository;

	@Autowired
	private SettlementRepository settlementRepository;

	@Autowired
	private RecruitmentRepository recruitmentRepository;

	@Autowired
	private MemberRepository memberRepository;

	private Recruitment recruitment;

	private Member member;

	@BeforeEach
	void setUp() {
		RecruitmentFixture fixture = new RecruitmentFixture(jdbcTemplate);
		long hostId = fixture.member("kim@example.com", "kim");
		long memberId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, payment_required, status, created_at, updated_at) "
				+ "VALUES (1, ?, 1, '제목', '장소', '2026-12-01 05:30:00', '2026-12-01 06:00:00', 6, 0, TRUE, 'OPEN', "
				+ "UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", hostId);
		recruitment = recruitmentRepository.findById(1L).orElseThrow();
		member = memberRepository.findById(memberId).orElseThrow();
	}

	@Test
	void mapsPaymentRequiredColumn() {
		assertThat(recruitment.isPaymentRequired()).isTrue();
	}

	@Test
	void persistsPaymentLifecycleAndMatchesGeneratedActiveColumn() {
		Payment payment = paymentRepository.saveAndFlush(ready());
		assertThat(activeMember(payment)).isNull();
		assertThat(payment.isActive()).isFalse();

		payment.startConfirming("tgen_persist", NOW);
		paymentRepository.flush();
		assertThat(activeMember(payment)).isEqualTo(member.getId());
		assertThat(payment.isActive()).isTrue();

		payment.markPaid(9000, NOW, "간편결제", true);
		PaymentCancel refund = paymentCancelRepository
				.saveAndFlush(PaymentCancel.request(payment, PaymentCancelReason.PARTICIPANT_CANCELLED, 9000));
		assertThat(activeMember(payment)).isEqualTo(member.getId());

		refund.markDone("tx-persist", NOW);
		paymentCancelRepository.flush();
		assertThat(activeMember(payment)).isNull();
		assertThat(payment.isActive()).isFalse();

		entityManager.clear();
		Payment reloaded = paymentRepository.findById(payment.getId()).orElseThrow();
		assertThat(reloaded.getStatus()).isEqualTo(PaymentStatus.PAID);
		assertThat(reloaded.getRefundedAmount()).isEqualTo(9000);
		assertThat(reloaded.getConfirmIdempotencyKey()).isEqualTo(payment.getConfirmIdempotencyKey());
		assertThat(reloaded.getOrderFingerprint()).hasSize(32);
		assertThat(reloaded.getCreatedAt()).isNotNull();
		PaymentCancel reloadedRefund = paymentCancelRepository.findByPaymentIdOrderById(payment.getId()).getFirst();
		assertThat(reloadedRefund.getStatus()).isEqualTo(PaymentCancelStatus.DONE);
		assertThat(reloadedRefund.getIdempotencyKey()).isEqualTo(refund.getIdempotencyKey());
	}

	@Test
	void rejectsSecondActivePaymentForSameMember() {
		Payment first = ready();
		first.startConfirming("tgen_first", NOW);
		paymentRepository.saveAndFlush(first);
		Payment second = ready();
		second.startConfirming("tgen_second", NOW);

		assertThatThrownBy(() -> paymentRepository.saveAndFlush(second))
				.isInstanceOf(DataIntegrityViolationException.class).hasMessageContaining("uk_payment_active");
	}

	@Test
	void findsPaymentOnlyForOwnerAndConfirmingState() {
		Payment payment = ready();
		payment.startConfirming("tgen_owner", NOW);
		paymentRepository.saveAndFlush(payment);

		assertThat(paymentRepository.findByRecruitmentIdAndMemberIdAndOrderId(1L, member.getId(), payment.getOrderId()))
				.isPresent();
		assertThat(paymentRepository.findByRecruitmentIdAndMemberIdAndOrderId(1L, member.getId() + 1,
				payment.getOrderId())).isEmpty();
		assertThat(paymentRepository.existsByRecruitmentIdAndStatus(1L, PaymentStatus.CONFIRMING)).isTrue();
		assertThat(paymentRepository.existsByRecruitmentIdAndStatus(1L, PaymentStatus.PAID)).isFalse();
	}

	@Test
	void persistsSettlementStates() {
		Payment payment = ready();
		payment.startConfirming("tgen_settle", NOW);
		payment.markPaid(9000, NOW, "카드", false);
		paymentRepository.save(payment);
		PaymentCancel rejected = paymentCancelRepository.save(
				PaymentCancel.rejectedPartialCancel(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500));
		Settlement settlement = settlementRepository.save(Settlement.waiting(payment, 4500));
		settlement.holdForRefundFailure(NOW);
		settlement.confirmReceipt(NOW);
		settlementRepository.flush();

		entityManager.clear();
		Settlement reloaded = settlementRepository.findByPaymentId(payment.getId()).orElseThrow();
		assertThat(reloaded.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
		assertThat(reloaded.getReceivedAt()).isEqualTo(NOW);
		assertThat(paymentCancelRepository.findById(rejected.getId()).orElseThrow().getStatus())
				.isEqualTo(PaymentCancelStatus.FAILED);
		assertThat(settlementRepository.findByPaymentRecruitmentIdOrderById(1L)).hasSize(1);
		// Codex 9-1 결함 1: 정산의 모집은 결제에서 도출한다.
		assertThat(reloaded.getRecruitment().getId()).isEqualTo(1L);
	}

	// Codex 9-1 결함 1: 다른 모집 결제의 정산은 그 결제의 모집으로만 조회된다.
	@Test
	void findsSettlementsThroughPaymentRecruitment() {
		jdbcTemplate.update("INSERT INTO recruitment (id, host_id, cafe_id, title, pickup_place, deadline_at, "
				+ "expected_return_at, max_quantity, ordered_quantity, payment_required, status, created_at, updated_at) "
				+ "SELECT 2, host_id, cafe_id, '다른 모집', pickup_place, deadline_at, expected_return_at, max_quantity, 0, "
				+ "TRUE, 'OPEN', created_at, updated_at FROM recruitment WHERE id = 1");
		Recruitment other = recruitmentRepository.findById(2L).orElseThrow();
		Payment payment = Payment.ready(other, member, PaymentProvider.TOSS, 9000, new byte[32]);
		payment.startConfirming("tgen_other", NOW);
		payment.markPaid(9000, NOW, "카드", true);
		paymentRepository.save(payment);
		settlementRepository.saveAndFlush(Settlement.waiting(payment, 9000));

		assertThat(settlementRepository.findByPaymentRecruitmentIdOrderById(1L)).isEmpty();
		assertThat(settlementRepository.findByPaymentRecruitmentIdOrderById(2L)).hasSize(1)
				.allSatisfy(settlement -> assertThat(settlement.getRecruitment().getId()).isEqualTo(2L));
	}

	private Payment ready() {
		return Payment.ready(recruitment, member, PaymentProvider.TOSS, 9000, new byte[32]);
	}

	private Long activeMember(Payment payment) {
		return jdbcTemplate.queryForObject("SELECT active_member_id FROM payment WHERE id = ?", Long.class,
				payment.getId());
	}

}
