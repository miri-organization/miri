package com.miri.backend.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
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

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentStatusResponse;
import com.miri.backend.payment.dto.PaymentSyncResponse;
import com.miri.backend.payment.gateway.FakePaymentGateway;
import com.miri.backend.payment.gateway.FakePaymentGateway.CancelBehavior;
import com.miri.backend.payment.service.PaymentService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.dto.PurchaseSheetResponse;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * Task 9-3: 환불(전액·부분), 참여자 결제 취소(A5), 환불 재동기화(A10), 구매 대상 제외(D4·D17), 요청 금액 상한(D6),
 * 확정 차액 환불과 정산(D7·D20), 모집 취소 환불(9.5.7), 담당자 현황(A6). Fake 결제 공급자와 Testcontainers MySQL을 쓰며 실제 토스
 * API를 부르지 않는다. 모든 테스트 끝에 환불 누계 불변식(I1·I2)을 확인한다.
 *
 * <pre>
 * host 담당자, lee·park·kim·choi 참여자. 모두 크로플 1 (3,000원)
 * </pre>
 */
@SpringBootTest(properties = "miri.payment.enabled=true")
@Import(TestcontainersConfiguration.class)
class PaymentRefundAndPurchaseTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private PaymentService paymentService;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private FakePaymentGateway gateway;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private RecruitmentFixture fixture;

	private long hostId;

	private long leeId;

	private long parkId;

	private long kimId;

	private long choiId;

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
		parkId = fixture.member("park@example.com", "park");
		kimId = fixture.member("kim@example.com", "kim");
		choiId = fixture.member("choi@example.com", "choi");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, new RecruitmentRequest("결제 모집", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 30)).recruitmentId();
		for (long member : List.of(hostId, leeId, parkId, kimId, choiId)) {
			participationService.replaceMyOrder(member, recruitmentId,
					new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 1))));
		}
	}

	@AfterEach
	void cleanUp() {
		try {
			assertRefundInvariants();
			assertThat(gateway.cancelCalls()).allSatisfy(call -> assertThat(call.inTransaction())
					.as("PG 취소는 트랜잭션 밖").isFalse());
		}
		finally {
			gateway.reset();
			fixture.deleteAll();
		}
	}

	// ── 참여자 결제 취소(A5) ──

	// 정상 전액 취소: 완료가 잔액·취소 이력으로 확인되면 환불 완료, 주문 잠금이 풀린다.
	@Test
	void participantCancelsWholePayment() {
		pay(leeId);

		MyPaymentResponse cancelled = paymentService.cancelMine(leeId, recruitmentId);

		assertThat(cancelled.state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		assertThat(cancelled.refundedAmount()).isEqualTo(3000);
		assertThat(cancelled.orderLocked()).isFalse();
		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> {
			assertThat(row).containsEntry("reason_type", "PARTICIPANT_CANCELLED").containsEntry("status", "DONE")
					.containsEntry("amount", 3000).containsEntry("transaction_key", "fake-tx-1");
		});
		assertThat(gateway.pgPayment(orderId(leeId)).balanceAmount()).isZero();
		// 잠금이 풀려 주문을 바꿀 수 있다.
		participationService.replaceMyOrder(leeId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 2))));
	}

	// 중복 요청: 처리 중이면 같은 환불 행·같은 멱등키로 다시 요청하고, 완료 뒤에는 취소할 결제가 없다.
	@Test
	void duplicateParticipantCancelReusesPendingRefund() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);

		MyPaymentResponse pending = paymentService.cancelMine(leeId, recruitmentId);
		assertThat(pending.state()).isEqualTo(MyPaymentResponse.State.REFUND_PENDING);
		assertThat(pending.refundPendingAmount()).isEqualTo(3000);
		assertThat(pending.orderLocked()).isTrue();

		gateway.lookupUnavailable(false);
		MyPaymentResponse retried = paymentService.cancelMine(leeId, recruitmentId);

		assertThat(retried.state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		assertThat(cancelRows(leeId)).hasSize(1);
		assertThat(gateway.cancelCalls()).hasSize(2).extracting(FakePaymentGateway.CancelCall::idempotencyKey)
				.containsOnly(gateway.cancelCalls().getFirst().idempotencyKey());
		assertThat(gateway.pgPayment(orderId(leeId)).cancels()).hasSize(1);
		assertError(() -> paymentService.cancelMine(leeId, recruitmentId), ErrorCode.PAYMENT_NOT_CANCELLABLE);
	}

	// 환불 성공 후 응답 유실 + 조회도 실패: 미확정(PENDING)으로 두고, 재동기화가 같은 멱등키로 다시 요청해 첫 응답으로 완료를 확인한다.
	@Test
	void resyncsRefundWhoseResponseWasLost() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.SUCCEED_THEN_LOSE_RESPONSE);
		gateway.lookupUnavailable(true);
		assertThat(paymentService.cancelMine(leeId, recruitmentId).state())
				.isEqualTo(MyPaymentResponse.State.REFUND_PENDING);
		assertThat(jdbcTemplate.queryForMap("SELECT status, attempts, last_error_code FROM payment_cancel"))
				.containsEntry("status", "PENDING").containsEntry("attempts", 1L)
				.containsEntry("last_error_code", "NETWORK");

		gateway.lookupUnavailable(false);
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 0, 0, 1, 0, 0));

		assertThat(paymentService.getMine(leeId, recruitmentId).state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		// PG에는 취소가 한 번만 있다.
		assertThat(gateway.pgPayment(orderId(leeId)).cancels()).hasSize(1);
		assertThat(gateway.cancelCalls()).extracting(FakePaymentGateway.CancelCall::idempotencyKey)
				.containsOnly(gateway.cancelCalls().getFirst().idempotencyKey());
	}

	// 응답이 유실돼도 조회로 완료가 확인되면 같은 요청 안에서 완료다(잔액·취소 이력 판정).
	@Test
	void confirmsLostRefundResponseByLookup() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.SUCCEED_THEN_LOSE_RESPONSE);

		assertThat(paymentService.cancelMine(leeId, recruitmentId).state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		assertThat(gateway.lookups()).isEqualTo(1);
	}

	// 확정 실패: 기존 결제가 유효하므로 잠금 유지, 구매 대상에 남는다. 새 요청은 새 환불 행·새 멱등키로 할 수 있다.
	@Test
	void keepsParticipantAsPurchaseTargetAfterCancelFailure() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.REJECT);

		MyPaymentResponse failed = paymentService.cancelMine(leeId, recruitmentId);

		assertThat(failed.state()).isEqualTo(MyPaymentResponse.State.PAID);
		assertThat(failed.refundFailed()).isTrue();
		assertThat(failed.orderLocked()).isTrue();
		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("status", "FAILED").containsEntry("last_error_code", "NOT_CANCELABLE_PAYMENT"));

		startPurchase();
		PurchaseSheetResponse sheet = purchaseService.getSheet(hostId, recruitmentId);
		assertThat(sheet.participants()).extracting(PurchaseSheetResponse.Participant::nickname)
				.containsExactly("host", "lee");
		assertThat(sheet.participants().get(1).paidAmount()).isEqualTo(3000);
	}

	@Test
	void allowsNewCancelAttemptAfterDefinitiveFailure() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.REJECT_ONCE);
		paymentService.cancelMine(leeId, recruitmentId);

		MyPaymentResponse retried = paymentService.cancelMine(leeId, recruitmentId);

		assertThat(retried.state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		assertThat(retried.refundFailed()).isFalse();
		assertThat(cancelRows(leeId)).extracting(row -> row.get("status")).containsExactly("FAILED", "DONE");
		assertThat(gateway.cancelCalls()).extracting(FakePaymentGateway.CancelCall::idempotencyKey).doesNotHaveDuplicates();
	}

	// 결과 미확정 취소가 있으면 구매 시작이 일시 제한되고, 완료가 확인되면 그 참여자를 빼고 시작한다.
	@Test
	void blocksPurchaseStartWhileRefundIsUnresolved() {
		pay(leeId);
		pay(parkId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		paymentService.cancelMine(leeId, recruitmentId);
		recruitmentService.close(hostId, recruitmentId);

		assertError(() -> purchaseService.start(hostId, recruitmentId), ErrorCode.PAYMENT_REFUND_IN_PROGRESS);

		gateway.lookupUnavailable(false);
		assertThat(paymentService.sync(hostId, recruitmentId).refunded()).isEqualTo(1);
		purchaseService.start(hostId, recruitmentId);
		assertThat(purchaseService.getSheet(hostId, recruitmentId).participants())
				.extracting(PurchaseSheetResponse.Participant::nickname).containsExactly("host", "park");
	}

	@Test
	void rejectsParticipantCancelAfterPurchaseStart() {
		pay(leeId);
		startPurchase();

		assertError(() -> paymentService.cancelMine(leeId, recruitmentId), ErrorCode.PAYMENT_NOT_CANCELLABLE);
		assertError(() -> paymentService.cancelMine(hostId, recruitmentId), ErrorCode.PAYMENT_NOT_CANCELLABLE);
		assertThat(gateway.cancelCalls()).isEmpty();
	}

	// ── 구매 시작과 구매 대상(D4, D17) ──

	// 미결제 참여자는 품목이 0·"결제 미완료"로 기록되고 구매 목록·수량·인원 집계·확정 조건에서 빠진다. 담당자는 항상 대상이다.
	@Test
	void excludesUnpaidParticipantsFromPurchase() {
		pay(leeId);
		pay(parkId);
		startPurchase();

		PurchaseSheetResponse sheet = purchaseService.getSheet(hostId, recruitmentId);

		assertThat(sheet.participants()).extracting(PurchaseSheetResponse.Participant::nickname)
				.containsExactly("host", "lee", "park");
		assertThat(sheet.participants().getFirst().paidAmount()).isNull();
		assertThat(sheet.targetParticipantCount()).isEqualTo(3);
		assertThat(sheet.totalQuantity()).isEqualTo(3);
		assertThat(sheet.excludedParticipants()).extracting(PurchaseSheetResponse.ExcludedParticipant::nickname)
				.containsExactly("kim", "choi");
		assertThat(sheet.excludedParticipants()).allSatisfy(excluded -> {
			assertThat(excluded.reason()).isEqualTo(PurchaseSheetResponse.ExclusionReason.UNPAID);
			assertThat(excluded.items()).singleElement().satisfies(item -> {
				assertThat(item.actualQuantity()).isZero();
				assertThat(item.shortageReason()).isEqualTo("결제 미완료");
			});
		});
		// 제외자 품목은 수정할 수 없고, 일괄 반영은 제외자의 예외 결과를 보지 않고 건너뛴다.
		long kimItem = orderItemId(kimId);
		assertError(() -> purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
				List.of(new PurchaseItemsRequest.Item(kimItem, 1, null)))), ErrorCode.PARTICIPATION_NOT_PAID);
		sheet = purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		assertThat(sheet.totalActualQuantity()).isEqualTo(3);
		// 요청 금액은 자동 계산(실제 수량 × 스냅샷 가격)되므로 남은 확정 조건이 없다. 정상 구매면 결제 금액과 같다.
		assertThat(sheet.blockers()).isEmpty();
		assertThat(sheet.participants()).filteredOn(participant -> !participant.host()).allSatisfy(participant -> {
			assertThat(participant.requestedAmount()).isEqualTo(participant.paidAmount());
			assertThat(participant.amountManual()).isFalse();
		});
		assertThat(jdbcTemplate.queryForObject("SELECT actual_quantity FROM order_item WHERE id = ?", Integer.class,
				kimItem)).isZero();
	}

	// 결제를 마친 비담당 참여자가 없으면 시작할 수 없다(담당자 주문은 세지 않는다).
	@Test
	void rejectsPurchaseStartWithoutPaidParticipants() {
		recruitmentService.close(hostId, recruitmentId);

		assertError(() -> purchaseService.start(hostId, recruitmentId), ErrorCode.NO_PAID_PARTICIPANTS);
		assertThat(recruitmentStatus()).isEqualTo("CLOSED");
	}

	// 결제 필수 모집은 담당자만 남아도 NO_OTHER_PARTICIPANTS가 아니라 NO_PAID_PARTICIPANTS다(9-3 검증 지적).
	@Test
	void rejectsHostOnlyPurchaseStartWithNoPaidParticipants() {
		for (long member : List.of(leeId, parkId, kimId, choiId)) {
			participationService.withdraw(member, recruitmentId);
		}
		recruitmentService.close(hostId, recruitmentId);

		assertError(() -> purchaseService.start(hostId, recruitmentId), ErrorCode.NO_PAID_PARTICIPANTS);
		assertThat(recruitmentStatus()).isEqualTo("CLOSED");
	}

	// 요청 금액은 결제 금액을 넘을 수 없다(D6).
	@Test
	void capsRequestedAmountAtPaidAmount() {
		pay(leeId);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));

		assertError(() -> setAmount(leeId, 3001), ErrorCode.REQUESTED_AMOUNT_EXCEEDS_PAID);
		setAmount(leeId, 3000);
		assertError(() -> setAmount(kimId, 100), ErrorCode.AMOUNT_NOT_EDITABLE);
	}

	// ── 구매 확정: 차액 환불과 정산(D7, D20) ──

	// 참여자별 차액: lee 2,000원(1,000원 부분 환불 + 정산 2,000), park 3,000원(정산만), kim 전량 미구매(전액 환불, 정산 없음).
	// 담당자와 제외자는 결제·정산이 없다.
	@Test
	void refundsDifferencePerParticipantOnConfirm() {
		pay(leeId);
		pay(parkId);
		pay(kimId);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
				List.of(new PurchaseItemsRequest.Item(orderItemId(kimId), 0, "품절"))));
		setAmount(leeId, 2000);
		setAmount(parkId, 3000);

		purchaseService.confirm(hostId, recruitmentId);

		assertThat(recruitmentStatus()).isEqualTo("PURCHASE_CONFIRMED");
		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("reason_type", "PURCHASE_ADJUSTMENT").containsEntry("amount", 1000)
				.containsEntry("status", "DONE"));
		assertThat(cancelRows(parkId)).isEmpty();
		assertThat(cancelRows(kimId)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("amount", 3000).containsEntry("status", "DONE"));
		assertThat(settlement(leeId)).containsEntry("amount", 2000).containsEntry("status", "WAITING");
		assertThat(settlement(parkId)).containsEntry("amount", 3000).containsEntry("status", "WAITING");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isEqualTo(2);
		assertThat(gateway.pgPayment(orderId(leeId)).balanceAmount()).isEqualTo(2000);
		assertThat(gateway.pgPayment(orderId(kimId)).balanceAmount()).isZero();
		// 정산 몫 + 환불 = 결제 금액(I3·I4)
		assertThat(paymentService.getMine(leeId, recruitmentId)).satisfies(mine -> {
			assertThat(mine.state()).isEqualTo(MyPaymentResponse.State.PARTIALLY_REFUNDED);
			assertThat(mine.settlement().amount() + mine.refundedAmount()).isEqualTo(mine.amount());
		});

		PaymentStatusResponse status = paymentService.getStatus(hostId, recruitmentId);
		assertThat(status.paidTotal()).isEqualTo(9000);
		assertThat(status.refundTotal()).isEqualTo(4000);
		assertThat(status.waitingTotal()).isEqualTo(5000);
		assertThat(status.paidTotal()).isEqualTo(status.refundTotal() + status.waitingTotal() + status.onHoldTotal()
				+ status.releasedTotal() + status.refundPendingTotal());
		assertThat(status.participants()).extracting(PaymentStatusResponse.Row::nickname)
				.containsExactly("host", "lee", "park", "kim");
		assertThat(status.excludedParticipants()).extracting(PaymentStatusResponse.Row::nickname)
				.containsExactly("choi");
	}

	// 요청 금액을 입력하지 않아도 실제 수량 × 스냅샷 가격으로 자동 계산된 금액으로 확정한다. lee는 2잔(6,000원)을 결제했고
	// 1잔만 샀으므로 자동 계산 3,000원이 정산 몫이 되고 차액 3,000원을 환불한다. park는 정상 구매라 환불이 없다.
	@Test
	void confirmsWithAutoCalculatedAmountsAndRefundsDifference() {
		participationService.replaceMyOrder(leeId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 2))));
		var prepared = paymentService.prepare(leeId, recruitmentId);
		assertThat(prepared.amount()).isEqualTo(6000);
		paymentService.confirm(leeId, recruitmentId, prepared.orderId(), "tgen_" + leeId, prepared.amount());
		pay(parkId);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		PurchaseSheetResponse sheet = purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
				List.of(new PurchaseItemsRequest.Item(orderItemId(leeId), 1, "품절"))));
		assertThat(sheet.participants()).filteredOn(participant -> participant.nickname().equals("lee"))
				.singleElement().satisfies(lee -> {
					assertThat(lee.requestedAmount()).isEqualTo(3000);
					assertThat(lee.paidAmount()).isEqualTo(6000);
					assertThat(lee.amountManual()).isFalse();
				});
		assertThat(sheet.blockers()).isEmpty();

		purchaseService.confirm(hostId, recruitmentId);

		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("reason_type", "PURCHASE_ADJUSTMENT").containsEntry("amount", 3000)
				.containsEntry("status", "DONE"));
		assertThat(cancelRows(parkId)).isEmpty();
		assertThat(settlement(leeId)).containsEntry("amount", 3000).containsEntry("status", "WAITING");
		assertThat(settlement(parkId)).containsEntry("amount", 3000).containsEntry("status", "WAITING");
		assertThat(jdbcTemplate.queryForObject("SELECT requested_amount FROM participation WHERE id = ?", Integer.class,
				participationId(leeId))).isEqualTo(3000);
	}

	// 부분 취소 불가 결제는 PG를 부르지 않고 환불 실패로 기록하며 그 정산 몫을 보류한다(D7).
	@Test
	void holdsSettlementWhenPartialCancelIsNotAllowed() {
		gateway.partialCancelable("tgen_" + leeId, false);
		pay(leeId);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		assertThat(purchaseService.getSheet(hostId, recruitmentId).participants().get(1).partialCancelable()).isFalse();
		setAmount(leeId, 2000);

		purchaseService.confirm(hostId, recruitmentId);

		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row)
				.containsEntry("status", "FAILED").containsEntry("last_error_code", "NOT_PARTIAL_CANCELABLE")
				.containsEntry("attempts", 0L));
		assertThat(settlement(leeId)).containsEntry("status", "ON_HOLD").containsEntry("hold_reason",
				"REFUND_INCOMPLETE");
		assertThat(gateway.cancelCalls()).isEmpty();
		assertThat(paymentService.getMine(leeId, recruitmentId).refundFailed()).isTrue();
	}

	// 복수 환불 중 일부 실패: 실패한 참여자만 정산 보류, 성공한 환불은 그대로 완료로 남는다. 확정도 유지된다.
	@Test
	void keepsSuccessfulRefundsWhenAnotherFails() {
		pay(leeId);
		pay(kimId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.REJECT);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		purchaseService.recordItems(hostId, recruitmentId, new PurchaseItemsRequest(
				List.of(new PurchaseItemsRequest.Item(orderItemId(kimId), 0, "품절"))));
		setAmount(leeId, 2500);

		purchaseService.confirm(hostId, recruitmentId);

		assertThat(recruitmentStatus()).isEqualTo("PURCHASE_CONFIRMED");
		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "FAILED"));
		assertThat(settlement(leeId)).containsEntry("status", "ON_HOLD").containsEntry("hold_reason",
				"REFUND_INCOMPLETE");
		assertThat(cancelRows(kimId)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "DONE"));
		assertThat(paymentService.getMine(kimId, recruitmentId).state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
	}

	// 확정 차액 환불이 미확정이면 정산은 대기로 남고, 재동기화로 완료된다. 확정은 이미 커밋돼 있다.
	@Test
	void resyncsUnresolvedAdjustmentRefund() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		setAmount(leeId, 1000);
		purchaseService.confirm(hostId, recruitmentId);
		assertThat(paymentService.getStatus(hostId, recruitmentId).refundPendingTotal()).isEqualTo(2000);

		gateway.lookupUnavailable(false);
		assertThat(paymentService.sync(hostId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 0, 0, 1, 0, 0));
		assertThat(settlement(leeId)).containsEntry("status", "WAITING").containsEntry("amount", 1000);
		assertThat(paymentService.getStatus(hostId, recruitmentId).refundTotal()).isEqualTo(2000);
	}

	// ── 모집 취소 환불(9.5.7) ──

	@Test
	void refundsAllPaymentsWhenRecruitmentIsCancelled() {
		pay(leeId);
		pay(parkId);

		recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null));

		assertThat(recruitmentStatus()).isEqualTo("CANCELLED");
		for (long member : List.of(leeId, parkId)) {
			assertThat(cancelRows(member)).singleElement().satisfies(row -> assertThat(row)
					.containsEntry("reason_type", "RECRUITMENT_CANCELLED").containsEntry("status", "DONE"));
			assertThat(paymentService.getMine(member, recruitmentId).state())
					.isEqualTo(MyPaymentResponse.State.REFUNDED);
		}
	}

	// 필수 검증(9-1 재검증 지적): 참여자 취소가 진행 중일 때 모집을 취소하면 그 결제에는 모집 취소 환불이 생기지 않는다(잔액 0).
	// 이후 참여자 취소가 확정 실패해 잔액이 다시 생기면 모집 취소 환불로 이어서 돌려준다. 이중 환불은 없다.
	@Test
	void refundsBalanceRegainedAfterParticipantCancelFailsPostRecruitmentCancel() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		paymentService.cancelMine(leeId, recruitmentId);

		recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null));
		assertThat(cancelRows(leeId)).extracting(row -> row.get("reason_type")).containsExactly("PARTICIPANT_CANCELLED");

		gateway.lookupUnavailable(false);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.REJECT_ONCE);
		assertThat(paymentService.sync(leeId, recruitmentId)).isEqualTo(new PaymentSyncResponse(0, 0, 0, 1, 1, 0));

		assertThat(cancelRows(leeId)).extracting(row -> row.get("reason_type") + ":" + row.get("status"))
				.containsExactly("PARTICIPANT_CANCELLED:FAILED", "RECRUITMENT_CANCELLED:DONE");
		assertThat(paymentService.getMine(leeId, recruitmentId).state()).isEqualTo(MyPaymentResponse.State.REFUNDED);
		assertThat(gateway.pgPayment(orderId(leeId)).cancels()).hasSize(1);
		assertThat(gateway.pgPayment(orderId(leeId)).balanceAmount()).isZero();
	}

	// 모집 취소 환불이 확정 실패하면 취소는 유지되고, 재동기화가 남은 잔액을 새 환불(새 멱등키)로 다시 요청한다.
	@Test
	void retriesFailedRecruitmentCancelRefundBySync() {
		pay(leeId);
		gateway.behaveOnCancel("tgen_" + leeId, CancelBehavior.REJECT_ONCE);
		recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null));
		assertThat(paymentService.getMine(leeId, recruitmentId).refundFailed()).isTrue();

		assertThat(paymentService.sync(hostId, recruitmentId).refunded()).isEqualTo(1);

		assertThat(cancelRows(leeId)).extracting(row -> row.get("status")).containsExactly("FAILED", "DONE");
	}

	// 구매 진행 중 취소(기록된 구매 없음)도 결제 완료 참여자에게 전액 환불한다.
	@Test
	void refundsWhenPurchasingRecruitmentIsCancelled() {
		pay(leeId);
		startPurchase();

		recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", true));

		assertThat(cancelRows(leeId)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "DONE"));
	}

	// ── 결제 공급자 불일치: 상태를 바꾸기 전에 503 ──

	@Test
	void rejectsConfirmAndCancelBeforeChangingStateOnProviderMismatch() {
		pay(leeId);
		jdbcTemplate.update("UPDATE payment SET provider = 'TOSS' WHERE member_id = ?", leeId);

		assertError(() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("사유", null)),
				ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		assertThat(recruitmentStatus()).isEqualTo("OPEN");

		startPurchase();
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		setAmount(leeId, 2000);
		assertError(() -> purchaseService.confirm(hostId, recruitmentId), ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		assertThat(recruitmentStatus()).isEqualTo("PURCHASING");

		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM payment_cancel", Integer.class)).isZero();
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
		assertThat(gateway.cancelCalls()).isEmpty();
	}

	@Test
	void rejectsParticipantCancelAndRefundSyncOnProviderMismatch() {
		pay(leeId);
		pay(parkId);
		jdbcTemplate.update("UPDATE payment SET provider = 'TOSS' WHERE member_id = ?", leeId);
		assertError(() -> paymentService.cancelMine(leeId, recruitmentId), ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		assertThat(cancelRows(leeId)).isEmpty();

		gateway.behaveOnCancel("tgen_" + parkId, CancelBehavior.TIMEOUT_BEFORE_CANCEL);
		gateway.lookupUnavailable(true);
		paymentService.cancelMine(parkId, recruitmentId);
		jdbcTemplate.update("UPDATE payment SET provider = 'TOSS' WHERE member_id = ?", parkId);
		gateway.lookupUnavailable(false);

		assertError(() -> paymentService.sync(hostId, recruitmentId), ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		assertThat(cancelRows(parkId)).singleElement().satisfies(row -> assertThat(row).containsEntry("status", "PENDING"));
		assertThat(gateway.cancelCalls()).hasSize(1);
	}

	// ── 결제 필수가 아닌 모집의 기존 동작 ──

	@Test
	void keepsExistingPurchaseFlowWithoutPaymentRequirement() {
		jdbcTemplate.update("UPDATE recruitment SET payment_required = FALSE WHERE id = ?", recruitmentId);
		startPurchase();
		PurchaseSheetResponse sheet = purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		assertThat(sheet.participants()).hasSize(5);
		assertThat(sheet.excludedParticipants()).isEmpty();
		assertThat(sheet.participants()).allSatisfy(participant -> assertThat(participant.paidAmount()).isNull());
		for (long member : List.of(leeId, parkId, kimId, choiId)) {
			setAmount(member, 9999);
		}

		purchaseService.confirm(hostId, recruitmentId);

		assertThat(recruitmentStatus()).isEqualTo("PURCHASE_CONFIRMED");
		assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM settlement", Integer.class)).isZero();
		assertError(() -> paymentService.getStatus(hostId, recruitmentId), ErrorCode.PAYMENT_NOT_REQUIRED);
		assertThat(gateway.cancelCalls()).isEmpty();
	}

	// ── helpers ──

	private void pay(long memberId) {
		String orderId = paymentService.prepare(memberId, recruitmentId).orderId();
		paymentService.confirm(memberId, recruitmentId, orderId, "tgen_" + memberId, 3000);
	}

	private void startPurchase() {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
	}

	private void setAmount(long memberId, int amount) {
		purchaseService.saveAmounts(hostId, recruitmentId, new PurchaseAmountsRequest(
				List.of(new PurchaseAmountsRequest.Item(participationId(memberId), amount))));
	}

	private long participationId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM participation WHERE recruitment_id = ? AND member_id = ?",
				Long.class, recruitmentId, memberId);
	}

	private long orderItemId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT id FROM order_item WHERE participation_id = ?", Long.class,
				participationId(memberId));
	}

	private String orderId(long memberId) {
		return jdbcTemplate.queryForObject("SELECT order_id FROM payment WHERE member_id = ? AND status = 'PAID'",
				String.class, memberId);
	}

	private List<Map<String, Object>> cancelRows(long memberId) {
		return jdbcTemplate.queryForList("SELECT c.reason_type, c.amount, c.status, c.attempts, c.last_error_code, "
				+ "c.transaction_key FROM payment_cancel c JOIN payment p ON p.id = c.payment_id WHERE p.member_id = ? "
				+ "ORDER BY c.id", memberId);
	}

	private Map<String, Object> settlement(long memberId) {
		return jdbcTemplate.queryForMap("SELECT s.amount, s.status, s.hold_reason FROM settlement s "
				+ "JOIN payment p ON p.id = s.payment_id WHERE p.member_id = ?", memberId);
	}

	private String recruitmentStatus() {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, recruitmentId);
	}

	/** I1·I2: 결제의 예약·완료 누계는 환불 행 합계와 같다. */
	private void assertRefundInvariants() {
		List<Map<String, Object>> mismatches = jdbcTemplate.queryForList("""
				SELECT p.id, p.refund_reserved_amount, p.refunded_amount,
				  COALESCE(SUM(CASE WHEN c.status IN ('PENDING', 'DONE') THEN c.amount END), 0) AS reserved,
				  COALESCE(SUM(CASE WHEN c.status = 'DONE' THEN c.amount END), 0) AS refunded
				FROM payment p LEFT JOIN payment_cancel c ON c.payment_id = p.id
				GROUP BY p.id, p.refund_reserved_amount, p.refunded_amount
				HAVING p.refund_reserved_amount <> reserved OR p.refunded_amount <> refunded
				""");
		assertThat(mismatches).as("환불 누계 불변식").isEmpty();
	}

	private static void assertError(org.assertj.core.api.ThrowableAssert.ThrowingCallable call, ErrorCode code) {
		assertThatThrownBy(call).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(code);
	}

}
