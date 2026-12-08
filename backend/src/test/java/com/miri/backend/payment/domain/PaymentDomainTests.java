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
			PaymentCancel cancel = PaymentCancel.request(payment, PaymentCancelReason.PARTICIPANT_CANCELLED, 9000);

			assertThat(payment.isActive()).isTrue();
			assertThat(payment.refundableAmount()).isZero();

			cancel.markDone("tx-1", NOW);
			assertThat(payment.isActive()).isFalse();
		}

		@Test
		void releasesReservationWhenRefundFails() {
			Payment payment = paid(9000, true);
			PaymentCancel cancel = PaymentCancel.request(payment, PaymentCancelReason.RECRUITMENT_CANCELLED, 9000);

			cancel.markFailed("NOT_CANCELABLE_PAYMENT");

			assertThat(cancel.getStatus()).isEqualTo(PaymentCancelStatus.FAILED);
			assertThat(payment.getRefundReservedAmount()).isZero();
			assertThat(payment.refundableAmount()).isEqualTo(9000);
		}

		@Test
		void preventsOverRefundAndDoubleResults() {
			Payment payment = paid(9000, true);
			PaymentCancel first = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 5000);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.RECRUITMENT_CANCELLED, 4001))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.RECRUITMENT_CANCELLED, 0))
					.isInstanceOf(IllegalArgumentException.class);

			first.markDone("tx-1", NOW);
			assertThatThrownBy(() -> first.markDone("tx-1", NOW)).isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> first.markFailed("X")).isInstanceOf(IllegalStateException.class);
			assertThat(payment.getRefundedAmount()).isEqualTo(5000);
		}

		@Test
		void refundsOnlyPaidPayments() {
			Payment payment = ready(9000);

			assertThatThrownBy(() -> PaymentCancel.request(payment, PaymentCancelReason.RECRUITMENT_CANCELLED, 100))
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

	@Nested
	class MockSettlement {

		@Test
		void releasesOnlyAfterReceiptAndCompletedRefunds() {
			Payment payment = paid(9000, true);
			PaymentCancel refund = PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 4500);
			Settlement settlement = Settlement.waiting(recruitment, payment, 4500);

			settlement.confirmReceipt(NOW, payment.hasPendingRefund() == false);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);
			assertThat(settlement.getReceivedAt()).isEqualTo(NOW);

			refund.markDone("tx-1", NOW);
			settlement.onRefundsCompleted(NOW.plusSeconds(1));
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThat(settlement.getReleasedAt()).isEqualTo(NOW.plusSeconds(1));
		}

		@Test
		void releasesImmediatelyWhenNoRefundIsPending() {
			Settlement settlement = Settlement.waiting(recruitment, paid(9000, true), 9000);

			settlement.onRefundsCompleted(NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);

			settlement.confirmReceipt(NOW, true);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThatThrownBy(() -> settlement.confirmReceipt(NOW, true)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}

		// D8: 수령 확인이 없으면 대기를 유지한다.
		@Test
		void staysWaitingWithoutReceipt() {
			Settlement settlement = Settlement.waiting(recruitment, paid(9000, true), 9000);

			settlement.onRefundsCompleted(NOW.plusSeconds(86_400 * 7));

			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.WAITING);
		}

		// D9: 미수령 신고는 보류이며, 이후 수령 확인하면 풀린다.
		@Test
		void holdsOnNonReceiptAndReleasesAfterLaterReceipt() {
			Settlement settlement = Settlement.waiting(recruitment, paid(9000, true), 9000);

			settlement.reportNonReceipt("  아직 못 받았어요 ", NOW);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
			assertThat(settlement.getHoldReason()).isEqualTo(SettlementHoldReason.NON_RECEIPT);
			assertThat(settlement.getIssueReason()).isEqualTo("아직 못 받았어요");
			assertThatThrownBy(() -> settlement.reportNonReceipt("또 신고", NOW)).isInstanceOf(BusinessException.class);

			settlement.confirmReceipt(NOW.plusSeconds(60), true);
			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.RELEASED);
			assertThat(settlement.getHoldReason()).isNull();
			assertThat(settlement.getIssueReason()).isNull();
		}

		@Test
		void rejectsNonReceiptAfterReceipt() {
			Payment payment = paid(9000, true);
			PaymentCancel.request(payment, PaymentCancelReason.PURCHASE_ADJUSTMENT, 1000);
			Settlement settlement = Settlement.waiting(recruitment, payment, 8000);
			settlement.confirmReceipt(NOW, false);

			assertThatThrownBy(() -> settlement.reportNonReceipt("못 받음", NOW)).isInstanceOf(BusinessException.class)
					.extracting("errorCode").isEqualTo(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}

		// D20: 환불이 실패하면 수령 확인이 있어도 완료되지 않는다.
		@Test
		void holdsOnRefundFailureEvenAfterReceipt() {
			Settlement settlement = Settlement.waiting(recruitment, paid(9000, true), 4500);
			settlement.holdForRefundFailure(NOW);

			settlement.confirmReceipt(NOW.plusSeconds(1), false);
			settlement.onRefundsCompleted(NOW.plusSeconds(2));

			assertThat(settlement.getStatus()).isEqualTo(SettlementStatus.ON_HOLD);
			assertThat(settlement.getHoldReason()).isEqualTo(SettlementHoldReason.REFUND_INCOMPLETE);
			assertThat(settlement.getReceivedAt()).isEqualTo(NOW.plusSeconds(1));
		}

		@Test
		void validatesSettlementCreation() {
			assertThatThrownBy(() -> Settlement.waiting(recruitment, ready(9000), 100))
					.isInstanceOf(IllegalStateException.class);
			assertThatThrownBy(() -> Settlement.waiting(recruitment, paid(9000, true), 0))
					.isInstanceOf(IllegalArgumentException.class);
			assertThatThrownBy(() -> Settlement.waiting(recruitment, paid(9000, true), 9001))
					.isInstanceOf(IllegalArgumentException.class);
			assertThat(Settlement.waiting(recruitment, paid(9000, true), 50).getAmount()).isEqualTo(50);
		}

		@ParameterizedTest
		@ValueSource(strings = { "", "   ", "줄\n바꿈", "줄\r바꿈", "구분 자", "구분 자", "탭\t문자" })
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

	// D4: 담당자와, 참여자 취소 환불이 없는 PAID 결제를 가진 참여자만 구매 대상이다.
	@Test
	void selectsPurchaseTargets() {
		Member a = withId(Member.create("a@example.com", "aaa"), 2L);
		Member b = withId(Member.create("b@example.com", "bbb"), 3L);
		Member c = withId(Member.create("c@example.com", "ccc"), 4L);
		Member d = withId(Member.create("d@example.com", "ddd"), 5L);
		Payment paidA = withId(paidBy(a), 10L);
		Payment paidB = withId(paidBy(b), 11L);
		PaymentCancel cancelB = PaymentCancel.request(paidB, PaymentCancelReason.PARTICIPANT_CANCELLED, 9000);
		Payment repaidB = withId(paidBy(b), 12L);
		Payment confirmingC = withId(Payment.ready(recruitment, c, PaymentProvider.TOSS, 9000, FINGERPRINT), 13L);
		confirmingC.startConfirming("tgen_c", NOW);
		Payment cancelledD = withId(paidBy(d), 14L);
		PaymentCancel cancelD = PaymentCancel.request(cancelledD, PaymentCancelReason.PARTICIPANT_CANCELLED, 9000);
		Payment adjustedA = paidA;
		PaymentCancel adjustA = PaymentCancel.request(adjustedA, PaymentCancelReason.PURCHASE_ADJUSTMENT, 9000);

		Set<Long> targets = PurchaseTargets.memberIds(1L, List.of(paidA, paidB, repaidB, confirmingC, cancelledD),
				List.of(cancelB, cancelD, adjustA));

		assertThat(targets).containsExactlyInAnyOrder(1L, 2L, 3L);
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
