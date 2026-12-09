package com.miri.backend.contribution;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doThrow;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.contribution.domain.PointLedger;
import com.miri.backend.contribution.domain.PointLedgerKind;
import com.miri.backend.contribution.repository.PointLedgerRepository;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 포인트와 업무 상태가 한 트랜잭션으로 커밋·롤백되는지(설계 §8.4, §12). 원장 저장이나 주문 삭제를 강제로 실패시킨다.
 * 업무 트랜잭션 전에 준비한 계정과 초기 지급(5P)은 별도 트랜잭션이라 남으며, 계정이 없을 때 지갑이 표시하는 값과 같다.
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class ContributionPointRollbackTests {

	private static final Instant NOW = Instant.parse("2026-12-09T01:00:00Z");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@MockitoSpyBean
	private PointLedgerRepository pointLedgerRepository;

	@MockitoSpyBean
	private ParticipationRepository participationRepository;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PaymentService paymentService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private FakePaymentGateway gateway;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private RecruitmentFixture fixture;

	private PointScenario scenario;

	private long hostId;

	private long leeId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		gateway.reset();
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		scenario = new PointScenario(jdbcTemplate, CLOCK, recruitmentService, participationService, paymentService,
				purchaseService);
		recruitmentId = scenario.recruitment(hostId);
	}

	@AfterEach
	void cleanUp() {
		try {
			scenario.assertLedgerInvariants();
		}
		finally {
			gateway.reset();
			fixture.deleteAll();
		}
	}

	// 예약 기록이 실패하면 참여·품목·주문 수량도 남지 않는다.
	@Test
	void rollsBackOrderWhenReservationFails() {
		failOn(PointLedgerKind.RESERVE);

		assertThatThrownBy(() -> scenario.order(leeId, recruitmentId)).isInstanceOf(IllegalStateException.class);

		assertThat(scenario.count("participation")).isZero();
		assertThat(scenario.count("order_item")).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT ordered_quantity FROM recruitment WHERE id = ?", Integer.class,
				recruitmentId)).isZero();
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME");
		assertThat(scenario.storedBalance(leeId)).isEqualTo(5);
	}

	// 반환을 기록한 뒤 주문 삭제가 실패하면 반환도 롤백된다.
	@Test
	void rollsBackReturnWhenWithdrawFails() {
		scenario.order(leeId, recruitmentId);
		doThrow(new IllegalStateException("삭제 실패")).when(participationRepository).delete(any());

		assertThatThrownBy(() -> participationService.withdraw(leeId, recruitmentId))
				.isInstanceOf(IllegalStateException.class);

		assertThat(scenario.count("participation")).isEqualTo(1);
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE");
		assertThat(scenario.storedBalance(leeId)).isEqualTo(4);
	}

	// 담당자 적립이 실패하면 수령 시각, 정산 전이, 참여자 확정이 모두 롤백된다. 다시 요청하면 정상 처리된다.
	@Test
	void rollsBackReceiptWhenEarnFails() {
		scenario.order(leeId, recruitmentId);
		scenario.pay(leeId, recruitmentId);
		scenario.confirmPurchase(hostId, recruitmentId, Map.of(leeId, 3000));
		failOn(PointLedgerKind.EARN);

		assertThatThrownBy(() -> paymentService.confirmPickup(leeId, recruitmentId))
				.isInstanceOf(IllegalStateException.class);

		assertThat(jdbcTemplate.queryForMap("SELECT status, received_at FROM settlement"))
				.containsEntry("status", "WAITING").containsEntry("received_at", null);
		assertThat(scenario.resolutions(leeId, recruitmentId)).isEmpty();
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME");
		assertThat(scenario.storedBalance(hostId)).isEqualTo(5);

		org.mockito.Mockito.reset(pointLedgerRepository);
		paymentService.confirmPickup(leeId, recruitmentId);

		assertThat(scenario.resolutions(leeId, recruitmentId)).containsExactly("CAPTURE");
		assertThat(scenario.ledger(hostId)).containsExactly("WELCOME", "EARN");
		assertThat(jdbcTemplate.queryForObject("SELECT status FROM settlement", String.class)).isEqualTo("RELEASED");
	}

	// 모집 취소 중 반환이 실패하면 취소와 환불 예약도 롤백되고 PG를 부르지 않는다.
	@Test
	void rollsBackCancelWhenReturnFails() {
		scenario.order(leeId, recruitmentId);
		scenario.pay(leeId, recruitmentId);
		failOn(PointLedgerKind.RETURN);
		int cancelCalls = gateway.cancelCalls().size();

		assertThatThrownBy(() -> recruitmentService.cancel(hostId, recruitmentId,
				new com.miri.backend.recruitment.dto.CancelRequest("취소", null)))
				.isInstanceOf(IllegalStateException.class);

		assertThat(jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class,
				recruitmentId)).isEqualTo("OPEN");
		assertThat(scenario.count("payment_cancel")).isZero();
		assertThat(gateway.cancelCalls()).hasSize(cancelCalls);
		assertThat(scenario.ledger(leeId)).containsExactly("WELCOME", "RESERVE");
		assertThat(List.of(scenario.storedBalance(leeId))).containsExactly(4L);
	}

	private void failOn(PointLedgerKind kind) {
		doThrow(new IllegalStateException(kind + " 기록 실패")).when(pointLedgerRepository)
				.save(argThat((PointLedger entry) -> entry != null && entry.getKind() == kind));
	}

}
