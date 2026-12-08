package com.miri.backend.payment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentContent;

/** 결제·환불·정산 상태 모델(설계서 5장)의 전이와 금액 불변식. */
class PaymentDomainTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:10:00Z");

	private static final byte[] FINGERPRINT = new byte[32];

	private Recruitment recruitment;

	private Member member;

	@BeforeEach
	void setUp() {
		Cafe cafe = BeanUtils.instantiateClass(Cafe.class);
		Instant deadline = Instant.parse("2026-12-01T05:30:00Z");
		recruitment = Recruitment.create(Member.create("kim@example.com", "kim"), cafe,
				new RecruitmentContent("제목", "장소", deadline, deadline.plusSeconds(1800), 6), true);
		member = Member.create("lee@example.com", "lee");
	}

	@Test
	void createsPaymentRequiredRecruitmentOnlyWhenRequested() {
		Cafe cafe = BeanUtils.instantiateClass(Cafe.class);
		Instant deadline = Instant.parse("2026-12-01T05:30:00Z");
		Recruitment plain = Recruitment.create(member, cafe,
				new RecruitmentContent("제목", "장소", deadline, deadline.plusSeconds(1800), 6));

		assertThat(plain.isPaymentRequired()).isFalse();
		assertThat(recruitment.isPaymentRequired()).isTrue();
	}

	@Nested
	class PaymentAttempt {

		@Test
		void startsReadyWithFixedKeysAndInactive() {
			Payment payment = ready(9000);

			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.READY);
			assertThat(payment.getOrderId()).startsWith("miri-");
			assertThat(payment.getConfirmIdempotencyKey()).isNotNull();
			assertThat(payment.isActive()).isFalse();
			assertThat(payment.refundableAmount()).isZero();
		}

		@ParameterizedTest
		@ValueSource(ints = { 99, 0, 1_000_001 })
		void rejectsAmountOutOfRange(int amount) {
			assertThatThrownBy(() -> ready(amount)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.PAYMENT_AMOUNT_OUT_OF_RANGE);
		}

		@Test
		void movesReadyToConfirmingToPaid() {
			Payment payment = ready(9000);

			payment.startConfirming("tgen_abc", NOW);
			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
			assertThat(payment.isActive()).isTrue();

			payment.markPaid(9000, NOW.plusSeconds(1), "간편결제", true);
			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
			assertThat(payment.getPartialCancelable()).isTrue();
			assertThat(payment.isActive()).isTrue();
			assertThat(payment.refundableAmount()).isEqualTo(9000);
		}

		@Test
		void rejectsApprovedAmountDifferentFromStoredAmount() {
			Payment payment = ready(9000);
			payment.startConfirming("tgen_abc", NOW);

			assertThatThrownBy(() -> payment.markPaid(8999, NOW, null, true))
					.isInstanceOf(IllegalArgumentException.class);
			assertThat(payment.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
		}

		@Test
		void failsFromReadyOrConfirmingOnly() {
			Payment ready = ready(9000);
			ready.markFailed("USER_CANCEL", NOW);
			assertThat(ready.getStatus()).isEqualTo(PaymentStatus.FAILED);

			Payment confirming = ready(9000);
			confirming.startConfirming("tgen_abc", NOW);
			confirming.markFailed("REJECT_CARD_PAYMENT", NOW);
			assertThat(confirming.isActive()).isFalse();

			Payment paid = paid(9000, true);
			assertThatThrownBy(() -> paid.markFailed("X", NOW)).isInstanceOf(IllegalStateException.class);
		}

		@Test
		void rejectsInvalidTransitionsAndPaymentKeys() {
			Payment payment = ready(9000);

			assertThatThrownBy(() -> payment.markPaid(9000, NOW, null, true)).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> payment.startConfirming("", NOW)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> payment.startConfirming("키 공백", NOW))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> payment.startConfirming("k".repeat(201), NOW))
					.isInstanceOf(IllegalArgumentException.class);

			payment.startConfirming("tgen_abc", NOW);
			assertThatThrownBy(() -> payment.startConfirming("tgen_abc", NOW))
					.isInstanceOf(IllegalStateException.class);
		}

		@Test
		void expiresReadyThirtyMinutesAfterCreation() {
			Payment payment = ready(9000);
			ReflectionTestUtils.setField(payment, "createdAt", NOW);

			assertThat(payment.isReadyExpiredAt(NOW.plusSeconds(1799))).isFalse();
			assertThat(payment.isReadyExpiredAt(NOW.plusSeconds(1800))).isTrue();

			payment.startConfirming("tgen_abc", NOW);
			assertThat(payment.isReadyExpiredAt(NOW.plusSeconds(3600))).isFalse();
		}

		@Test
		void comparesOrderFingerprint() {
			byte[] fingerprint = new byte[32];
			fingerprint[0] = 1;
			Payment payment = Payment.ready(recruitment, member, PaymentProvider.TOSS, 9000, fingerprint);
			fingerprint[0] = 2;

			assertThat(payment.matchesOrder(new byte[32])).isFalse();
			byte[] expected = new byte[32];
			expected[0] = 1;
			assertThat(payment.matchesOrder(expected)).isTrue();
		}

	}

	@Nested
	class Refund {

		@Test
		void reservesThenCompletesPartialRefund() {
			Payment payment = paid(9000, true);

			PaymentCancel cancel = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.PENDING);
			assertThat(payment.getRefundReservedAmount()).isEqualTo(4500);
			assertThat(payment.hasPendingRefund()).isTrue();
			assertThat(payment.refundableAmount()).isEqualTo(4500);

			cancel.recordAttempt("PROVIDER_ERROR");
			assertThat(cancel.getAttempts()).isEqualTo(1);
			assertThat(cancel.isPending()).isTrue();

			cancel.markDone("tx-1", NOW);
			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.DONE);
			assertThat(payment.getRefundedAmount()).isEqualTo(4500);
			assertThat(payment.hasPendingRefund()).isFalse();
			assertThat(payment.isActive()).isTrue();
		}

		// 주문 잠금은 환불이 "완료"돼야 풀린다(D5).
		@Test
		void keepsPaymentActiveUntilFullRefundCompletes() {
			Payment payment = paid(9000, true);
			PaymentCancel cancel = PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED);

			assertThat(cancel.getAmount()).isEqualTo(9000);
			assertThat(payment.isActive()).isTrue();
			assertThat(payment.refundableAmount()).isZero();

			cancel.markDone("tx-1", NOW);
			assertThat(payment.isActive()).isFalse();
		}

		@Test
		void releasesReservationWhenRefundFails() {
			Payment payment = paid(9000, true);
			PaymentCancel cancel = PaymentCancel.requestRemaining(payment, PaymentCancelReason.RECRUITMENT_CANCELLED);

			cancel.markFailed("NOT_CANCELABLE_PAYMENT");

			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.FAILED);
			assertThat(payment.getRefundReservedAmount()).isZero();
			assertThat(payment.refundableAmount()).isEqualTo(9000);
			assertThat(payment.isActive()).isTrue();
		}

		@Test
		void preventsOverRefundAndDoubleResults() {
			Payment payment = paid(9000, true);
			PaymentCancel first = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 5000);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4001))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 0))
					.isInstanceOf(IllegalArgumentException.class);

			first.markDone("tx-1", NOW);
			assertThatThrownBy(() -> first.markDone("tx-1", NOW)).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> first.markFailed("X")).isInstanceOf(IllegalStateException.class);
			assertThat(payment.getRefundedAmount()).isEqualTo(5000);
		}

		@Test
		void refundsOnlyPaidPayments() {
			Payment payment = ready(9000);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 100))
					.isInstanceOf(IllegalStateException.class);
		}

		// D7: isPartialCancelable = false이면 PG를 호출하지 않고 실패로 기록한다.
		@Test
		void recordsRejectedPartialCancelWithoutReservation() {
			Payment payment = paid(9000, false);

			PaymentCancel cancel = PaymentCancel.rejectedPartialCancel(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT,
					4500);

			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.FAILED);
			assertThat(cancel.getLastErrorCode()).isEqualTo(PaymentCancel.NOT_PARTIAL_CANCELABLE);
			assertThat(payment.getRefundReservedAmount()).isZero();
			assertThatThrownBy(() -> PaymentCancel.rejectedPartialCancel(payment,
					PaymentCancelReason.PURCHASE_ADJUSTMENT, 9000)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> PaymentCancel.rejectedPartialCancel(paid(9000, true),
					PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500)).isInstanceOf(IllegalStateException.class);
		}

	}

	/** Codex 9-1 검증 결함 3: 참여자 직접 취소는 남은 잔액 전체만 환불한다. */
	@Nested
	class ParticipantCancellation {

		@ParameterizedTest
		@ValueSource(ints = { 1, 4500, 8999 })
		void rejectsPartialParticipantCancellation(int amount) {
			Payment payment = paid(9000, true);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.PARTICIPANT_CANCELLED, amount))
					.isInstanceOf(IllegalArgumentException.class);
			assertThat(payment.getRefundReservedAmount()).isZero();
		}

		@Test
		void rejectsPartialRecruitmentCancellationAndAdjustmentWithoutAmount() {
			Payment payment = paid(9000, true);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.RECRUITMENT_CANCELLED, 1))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> PaymentCancel.requestRemaining(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT))
					.isInstanceOf(IllegalArgumentException.class);
		}

		// 결과 미확정(PENDING)이면 새 요청을 만들지 않고 같은 행으로 재요청한다.
		@Test
		void rejectsSecondRequestWhileRefundIsPending() {
			Payment payment = paid(9000, true);
			PaymentCancel pending = PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED);
			pending.recordAttempt(null);

			assertThatThrownBy(() -> PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED))
					.isInstanceOf(IllegalStateException.class);
			assertThat(payment.getRefundReservedAmount()).isEqualTo(9000);
			assertThat(payment.isActive()).isTrue();
		}

		// 확정 실패 뒤에는 기존 결제가 유효하고, 같은 사유를 새 행으로 다시 요청할 수 있다. 이중 환불은 생기지 않는다.
		@Test
		void allowsRetryAfterDefinitiveFailureWithoutDoubleRefund() {
			Payment payment = paid(9000, true);
			PaymentCancel failed = PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED);
			failed.markFailed("NOT_CANCELABLE_PAYMENT");
			assertThat(payment.isActive()).isTrue();

			PaymentCancel retry = PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED);
			assertThat(retry.getIdempotencyKey()).isNotEqualTo(failed.getIdempotencyKey());
			retry.markDone("tx-retry", NOW);

			assertThat(payment.getRefundedAmount()).isEqualTo(9000);
			assertThat(payment.isActive()).isFalse();
			assertThatThrownBy(() -> PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED))
					.isInstanceOf(IllegalArgumentException.class);
		}

	}

	/** Codex 9-1 검증 결함 4: 잘못된 완료 입력으로 결제 누계나 환불 상태가 일부만 바뀌지 않는다. */
	@Nested
	class RefundCompletionValidation {

		@Test
		void rejectsInvalidCompletionWithoutPartialChanges() {
			Payment payment = paid(9000, true);
			PaymentCancel cancel = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);

			assertThatThrownBy(() -> cancel.markDone("tx-1", null)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> cancel.markDone(null, NOW)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> cancel.markDone(" ", NOW)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> cancel.markDone("t".repeat(65), NOW)).isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> cancel.markDone("키", NOW)).isInstanceOf(IllegalArgumentException.class);

			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.PENDING);
			assertThat(cancel.getTransactionKey()).isNull();
			assertThat(cancel.getCanceledAt()).isNull();
			assertThat(payment.getRefundedAmount()).isZero();
			assertThat(payment.getRefundReservedAmount()).isEqualTo(4500);

			cancel.markDone("t".repeat(64), NOW);
			assertThat(payment.getRefundedAmount()).isEqualTo(4500);
		}

		@Test
		void rejectsInvalidFailureAndPaymentTimestamps() {
			Payment payment = paid(9000, true);
			PaymentCancel cancel = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);

			assertThatThrownBy(() -> cancel.markFailed("E".repeat(65))).isInstanceOf(IllegalArgumentException.class);
			assertThat(payment.getRefundReservedAmount()).isEqualTo(4500);

			Payment confirming = ready(9000);
			assertThatThrownBy(() -> confirming.startConfirming("tgen", null)).isInstanceOf(IllegalArgumentException.class);
			assertThat(confirming.getStatus()).isEqualTo(PaymentStatus.READY);
			confirming.startConfirming("tgen", NOW);
			assertThatThrownBy(() -> confirming.markPaid(9000, null, null, true))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> confirming.markFailed("X", null)).isInstanceOf(IllegalArgumentException.class);
			assertThat(confirming.getStatus()).isEqualTo(PaymentStatus.CONFIRMING);
		}

	}

	@Nested
	class MockSettlement {

		/** Codex 9-1 검증 결함 1: 정산의 모집은 결제에서 도출되어 다른 모집과 연결될 수 없다. */
		@Test
		void derivesRecruitmentFromPayment() {
			Payment payment = paid(9000, true);

			assertThat(Settlement.waiting(payment, 9000).getRecruitment()).isSameAs(payment.getRecruitment());
		}

		@Test
		void releasesOnlyAfterReceiptAndCompletedRefunds() {
			Payment payment = paid(9000, true);
			PaymentCancel refund = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			Settlement settlement = Settlement.waiting(payment, 4500);

			settlement.confirmReceipt(NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);
			assertThat(settlement.getReceivedAt()).isEqualTo(NOW);

			refund.markDone("tx-1", NOW);
			settlement.onRefundStateChanged(NOW.plusSeconds(1));
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThat(settlement.getReleasedAt()).isEqualTo(NOW.plusSeconds(1));
		}

		/** Codex 9-1 검증 결함 2: 환불이 PENDING이면 호출자가 무엇을 넘기든 완료되지 않는다(D20). */
		@Test
		void staysWaitingWhileRequiredRefundIsPending() {
			Payment payment = paid(9000, true);
			PaymentCancel refund = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			refund.recordAttempt("PROVIDER_ERROR");
			Settlement settlement = Settlement.waiting(payment, 4500);

			settlement.confirmReceipt(NOW);
			settlement.onRefundStateChanged(NOW.plusSeconds(1));

			assertThat(settlement.isRequiredRefundCompleted()).isFalse();
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);
		}

		/** 결함 2: 필요한 환불이 확정 실패하면(예약 해제) 수령 확인이 있어도 완료되지 않는다. */
		@Test
		void staysUnreleasedWhenRequiredRefundFailed() {
			Payment payment = paid(9000, true);
			PaymentCancel refund = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			Settlement settlement = Settlement.waiting(payment, 4500);
			refund.markFailed("NOT_CANCELABLE_AMOUNT");

			settlement.confirmReceipt(NOW);
			settlement.onRefundStateChanged(NOW.plusSeconds(1));
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);

			settlement.holdForRefundFailure(NOW.plusSeconds(2));
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
			assertThat(settlement.getHoldReason()).isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
		}

		/** 결함 2: 필요한 환불을 아직 예약하지 않았거나 일부만 완료됐으면 완료되지 않는다. */
		@Test
		void staysWaitingUntilWholeRequiredRefundCompletes() {
			Payment notRequested = paid(9000, true);
			Settlement waiting = Settlement.waiting(notRequested, 4500);
			waiting.confirmReceipt(NOW);
			assertThat(waiting.requiredRefundAmount()).isEqualTo(4500);
			assertThat(waiting.getStatus()).isEqualTo(SettlementStatus.WAITING);

			Payment adjusted = paid(9000, true);
			PaymentCancel done = PaymentCancel.request(adjusted, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			Settlement settlement = Settlement.waiting(adjusted, 4500);
			done.markDone("tx-1", NOW);
			settlement.confirmReceipt(NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
		}

		/** 결함 2: 정산 금액과 이미 예약된 환불의 합이 결제 금액을 넘으면 정산을 만들 수 없다. */
		@Test
		void rejectsSettlementInconsistentWithReservedRefunds() {
			Payment refunded = paid(9000, true);
			PaymentCancel.requestRemaining(refunded, PaymentCancelReason.PARTICIPANT_CANCELLED);
			assertThatThrownBy(() -> Settlement.waiting(refunded, 1)).isInstanceOf(IllegalStateException.class);

			Payment adjusted = paid(9000, true);
			PaymentCancel.request(adjusted, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			assertThatThrownBy(() -> Settlement.waiting(adjusted, 4501)).isInstanceOf(IllegalStateException.class);
			assertThat(Settlement.waiting(adjusted, 4500).requiredRefundAmount()).isEqualTo(4500);
		}

		@Test
		void releasesImmediatelyWhenNoRefundIsRequired() {
			Settlement settlement = Settlement.waiting(paid(9000, true), 9000);

			settlement.onRefundStateChanged(NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);

			settlement.confirmReceipt(NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThatThrownBy(() -> settlement.confirmReceipt(NOW)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}

		// D8: 수령 확인이 없으면 대기를 유지한다.
		@Test
		void staysWaitingWithoutReceipt() {
			Settlement settlement = Settlement.waiting(paid(9000, true), 9000);

			settlement.onRefundStateChanged(NOW.plusSeconds(86_400 * 7));

			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);
		}

		// D9: 미수령 신고는 보류이며, 이후 수령 확인하면 풀린다.
		@Test
		void holdsOnNonReceiptAndReleasesAfterLaterReceipt() {
			Settlement settlement = Settlement.waiting(paid(9000, true), 9000);

			settlement.reportNonReceipt("  아직 못 받았어요 ", NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
			assertThat(settlement.getHoldReason()).isEqualTo(SettlementHoldReason.NON_RECEIPT);
			assertThat(settlement.getIssueReason()).isEqualTo("아직 못 받았어요");
			assertThatThrownBy(() -> settlement.reportNonReceipt("또 신고", NOW)).isInstanceOf(BusinessException.class);

			settlement.confirmReceipt(NOW.plusSeconds(60));
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThat(settlement.getHoldReason()).isNull();
			assertThat(settlement.getIssueReason()).isNull();
		}

		@Test
		void rejectsNonReceiptAfterReceipt() {
			Payment payment = paid(9000, true);
			PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 1000);
			Settlement settlement = Settlement.waiting(payment, 8000);
			settlement.confirmReceipt(NOW);

			assertThatThrownBy(() -> settlement.reportNonReceipt("못 받음", NOW)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}

		// D20: 환불 실패 보류는 수령 확인과 이후 환불 상태 변경으로도 풀리지 않는다.
		@Test
		void holdsOnRefundFailureEvenAfterReceipt() {
			Settlement settlement = Settlement.waiting(paid(9000, true), 4500);
			settlement.holdForRefundFailure(NOW);

			settlement.confirmReceipt(NOW.plusSeconds(1));
			settlement.onRefundStateChanged(NOW.plusSeconds(2));

			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
			assertThat(settlement.getHoldReason()).isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
			assertThat(settlement.getReceivedAt()).isEqualTo(NOW.plusSeconds(1));
		}

		@Test
		void validatesSettlementCreation() {
			assertThatThrownBy(() -> Settlement.waiting(ready(9000), 100)).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> Settlement.waiting(paid(9000, true), 0))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> Settlement.waiting(paid(9000, true), 9001))
					.isInstanceOf(IllegalArgumentException.class);
			assertThat(Settlement.waiting(paid(9000, true), 50).getAmount()).isEqualTo(50);
		}

		@ParameterizedTest
		@ValueSource(strings = { "", "   ", "줄\n바꿈", "줄\r바꿈", "구분\u2028자", "구분\u2029자", "탭\t문자" })
		void rejectsInvalidIssueReason(String reason) {
			assertThatThrownBy(() -> Settlement.issueReason(reason)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.INVALID_PICKUP_ISSUE_REASON);
		}

		@Test
		void limitsIssueReasonToHundredCodePoints() {
			assertThat(Settlement.issueReason("가".repeat(100))).hasSize(100);
			assertThatThrownBy(() -> Settlement.issueReason("가".repeat(101))).isInstanceOf(BusinessException.class);
			assertThatThrownBy(() -> Settlement.issueReason(null)).isInstanceOf(BusinessException.class);
		}

	}

	/**
	 * D4·D5: 담당자와, 참여자 직접 취소가 진행 중이거나 완료되지 않은 PAID 결제를 가진 참여자만 구매 대상이다.
	 * 참여자 취소가 확정 실패하면 구매 대상에 남고, 확정 차액 전액 환불은 구매 대상에서 빼지 않는다.
	 */
	@Test
	void selectsPurchaseTargets() {
		Member a = withId(Member.create("a@example.com", "aaa"), 2L);
		Member b = withId(Member.create("b@example.com", "bbb"), 3L);
		Member c = withId(Member.create("c@example.com", "ccc"), 4L);
		Member d = withId(Member.create("d@example.com", "ddd"), 5L);
		Member e = withId(Member.create("e@example.com", "eee"), 6L);
		Member f = withId(Member.create("f@example.com", "fff"), 7L);
		Payment paidA = withId(paidBy(a), 10L);
		PaymentCancel adjustA = PaymentCancel.request(paidA, PaymentCancelReason.PURCHASE_ADJUSTMENT, 9000);
		Payment cancelledB = withId(paidBy(b), 11L);
		PaymentCancel doneB = PaymentCancel.requestRemaining(cancelledB, PaymentCancelReason.PARTICIPANT_CANCELLED);
		doneB.markDone("tx-b", NOW);
		Payment repaidB = withId(paidBy(b), 12L);
		Payment confirmingC = withId(Payment.ready(recruitment, c, PaymentProvider.TOSS, 9000, FINGERPRINT), 13L);
		confirmingC.startConfirming("tgen_c", NOW);
		Payment cancelledD = withId(paidBy(d), 14L);
		PaymentCancel doneD = PaymentCancel.requestRemaining(cancelledD, PaymentCancelReason.PARTICIPANT_CANCELLED);
		doneD.markDone("tx-d", NOW);
		Payment failedE = withId(paidBy(e), 15L);
		PaymentCancel failE = PaymentCancel.requestRemaining(failedE, PaymentCancelReason.PARTICIPANT_CANCELLED);
		failE.markFailed("NOT_CANCELABLE_PAYMENT");
		Payment pendingF = withId(paidBy(f), 16L);
		PaymentCancel pendF = PaymentCancel.requestRemaining(pendingF, PaymentCancelReason.PARTICIPANT_CANCELLED);

		Set<Long> targets = PurchaseTargets.memberIds(1L,
				List.of(paidA, cancelledB, repaidB, confirmingC, cancelledD, failedE, pendingF),
				List.of(adjustA, doneB, doneD, failE, pendF));

		assertThat(targets).containsExactlyInAnyOrder(1L, 2L, 3L, 6L);
	}

	/** D19와 결함 3: 승인 처리 중이거나 참여자 취소가 미확정이면 구매 시작을 막고, READY와 확정 실패는 막지 않는다. */
	@Test
	void blocksPurchaseStartOnlyForUnresolvedPayments() {
		Payment readyPayment = ready(9000);
		Payment failedCancel = paid(9000, true);
		PaymentCancel failed = PaymentCancel.requestRemaining(failedCancel, PaymentCancelReason.PARTICIPANT_CANCELLED);
		failed.markFailed("NOT_CANCELABLE_PAYMENT");
		assertThat(PurchaseTargets.purchaseStartBlocker(List.of(readyPayment, failedCancel), List.of(failed))).isEmpty();

		Payment pendingCancel = paid(9000, true);
		PaymentCancel pending = PaymentCancel.requestRemaining(pendingCancel, PaymentCancelReason.PARTICIPANT_CANCELLED);
		assertThat(PurchaseTargets.purchaseStartBlocker(List.of(pendingCancel), List.of(pending)))
				.contains(ErrorCode.PAYMENT_REFUND_IN_PROGRESS);

		Payment confirming = ready(9000);
		confirming.startConfirming("tgen_confirming", NOW);
		assertThat(PurchaseTargets.purchaseStartBlocker(List.of(confirming, pendingCancel), List.of(pending)))
				.contains(ErrorCode.PAYMENT_CONFIRMATION_IN_PROGRESS);
	}

	private Payment ready(int amount) {
		return Payment.ready(recruitment, member, PaymentProvider.TOSS, amount, FINGERPRINT);
	}

	private Payment paid(int amount, boolean partialCancelable) {
		Payment payment = ready(amount);
		payment.startConfirming("tgen_" + System.nanoTime(), NOW);
		payment.markPaid(amount, NOW, "카드", partialCancelable);
		return payment;
	}

	private Payment paidBy(Member payer) {
		Payment payment = Payment.ready(recruitment, payer, PaymentProvider.TOSS, 9000, FINGERPRINT);
		payment.startConfirming("tgen_" + System.nanoTime(), NOW);
		payment.markPaid(9000, NOW, "카드", true);
		return payment;
	}

	private static <T> T withId(T entity, Long id) {
		ReflectionTestUtils.setField(entity, "id", id);
		return entity;
	}

}
