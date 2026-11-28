package com.miri.backend.recruitment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;

class RecruitmentTests {

	private static final Instant CREATED = Instant.parse("2026-12-01T05:00:00Z");

	private static final Instant DEADLINE = Instant.parse("2026-12-01T05:30:00Z");

	private Recruitment recruitment;

	@BeforeEach
	void setUp() {
		// 카페는 조회 전용 엔티티라 생성 메서드가 없다.
		Cafe cafe = BeanUtils.instantiateClass(Cafe.class);
		recruitment = Recruitment.create(Member.create("kim@example.com", "kim"), cafe,
				new RecruitmentContent("제목", "장소", DEADLINE, DEADLINE.plusSeconds(1800), 6));
	}

	@Test
	void startsOpenWithoutOrders() {
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.getOrderedQuantity()).isZero();
		assertThat(recruitment.getClosedAt()).isNull();
	}

	// 현재 시각 >= 마감 시각이면 CLOSED다. 저장 상태는 바뀌지 않는다.
	@Test
	void becomesLogicallyClosedExactlyAtDeadline() {
		assertThat(recruitment.statusAt(DEADLINE.minusNanos(1000))).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.statusAt(DEADLINE)).isEqualTo(RecruitmentStatus.CLOSED);
		assertThat(recruitment.closedAtView(DEADLINE.minusNanos(1000))).isNull();
		assertThat(recruitment.closedAtView(DEADLINE)).isEqualTo(DEADLINE);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
	}

	@Test
	void closesManuallyBeforeDeadline() {
		Instant now = CREATED.plusSeconds(60);

		recruitment.close(now);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.CLOSED);
		assertThat(recruitment.getClosedAt()).isEqualTo(now);
		assertThat(recruitment.getDeadlineAt()).isEqualTo(DEADLINE);
	}

	@Test
	void rejectsCloseAfterDeadlineWithoutChangingState() {
		assertRejected(() -> recruitment.close(DEADLINE), ErrorCode.RECRUITMENT_NOT_OPEN);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.getClosedAt()).isNull();
	}

	@Test
	void cancelsOpenRecruitmentWithoutClosedAt() {
		Instant now = CREATED.plusSeconds(60);

		recruitment.cancel("사유", now);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.CANCELLED);
		assertThat(recruitment.getCancelReason()).isEqualTo("사유");
		assertThat(recruitment.getCancelledAt()).isEqualTo(now);
		assertThat(recruitment.getClosedAt()).isNull();
	}

	@Test
	void recordsTimeCloseWhenCancellingAfterDeadline() {
		Instant now = DEADLINE.plusSeconds(60);

		recruitment.cancel("사유", now);

		assertThat(recruitment.getClosedAt()).isEqualTo(DEADLINE);
		assertThat(recruitment.getCancelledAt()).isEqualTo(now);
	}

	@Test
	void keepsManualCloseTimeWhenCancellingClosedRecruitment() {
		Instant closed = CREATED.plusSeconds(60);
		recruitment.close(closed);

		recruitment.cancel("사유", DEADLINE.plusSeconds(60));

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.CANCELLED);
		assertThat(recruitment.getClosedAt()).isEqualTo(closed);
	}

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "PURCHASING", "PURCHASE_CONFIRMED", "COMPLETED", "CANCELLED" })
	void rejectsCancelAndCloseInLaterStates(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.cancel("사유", CREATED), ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED);
		assertRejected(() -> recruitment.close(CREATED), ErrorCode.RECRUITMENT_NOT_OPEN);
		assertThat(recruitment.getStatus()).isEqualTo(status);
	}

	@Test
	void startsPurchaseAfterManualClose() {
		Instant closed = CREATED.plusSeconds(60);
		recruitment.close(closed);
		Instant now = CREATED.plusSeconds(120);

		recruitment.startPurchase(now, true);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.PURCHASING);
		assertThat(recruitment.getPurchaseStartedAt()).isEqualTo(now);
		assertThat(recruitment.getClosedAt()).isEqualTo(closed);
	}

	// 시간 마감 뒤의 구매 시작은 마감 기록을 함께 남긴다(모집 정책 4.2).
	@Test
	void recordsTimeCloseWhenStartingPurchase() {
		recruitment.startPurchase(DEADLINE, true);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.PURCHASING);
		assertThat(recruitment.getClosedAt()).isEqualTo(DEADLINE);
		assertThat(recruitment.getPurchaseStartedAt()).isEqualTo(DEADLINE);
	}

	@Test
	void rejectsPurchaseStartBeforeDeadline() {
		assertRejected(() -> recruitment.startPurchase(DEADLINE.minusNanos(1000), true), ErrorCode.RECRUITMENT_NOT_CLOSED);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.getClosedAt()).isNull();
	}

	// 상태를 먼저 검사한다. 상태가 맞을 때만 참여자 조건을 본다.
	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "PURCHASING", "PURCHASE_CONFIRMED", "COMPLETED", "CANCELLED" })
	void rejectsPurchaseStartInOtherStates(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.startPurchase(DEADLINE, false), ErrorCode.RECRUITMENT_NOT_CLOSED);
		assertThat(recruitment.getStatus()).isEqualTo(status);
		assertThat(recruitment.getPurchaseStartedAt()).isNull();
	}

	@Test
	void rejectsPurchaseStartWithoutOtherParticipants() {
		assertRejected(() -> recruitment.startPurchase(DEADLINE, false), ErrorCode.NO_OTHER_PARTICIPANTS);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.getClosedAt()).isNull();
	}

	@Test
	void cancelsPurchasingAndKeepsPurchaseStart() {
		recruitment.startPurchase(DEADLINE, true);
		Instant now = DEADLINE.plusSeconds(600);

		recruitment.cancelPurchasing("카페 휴무", now);

		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.CANCELLED);
		assertThat(recruitment.getCancelReason()).isEqualTo("카페 휴무");
		assertThat(recruitment.getCancelledAt()).isEqualTo(now);
		assertThat(recruitment.getPurchaseStartedAt()).isEqualTo(DEADLINE);
		assertThat(recruitment.getClosedAt()).isEqualTo(DEADLINE);
	}

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "OPEN", "CLOSED", "PURCHASE_CONFIRMED", "COMPLETED", "CANCELLED" })
	void requiresPurchasingForPurchaseActions(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.requirePurchasing(CREATED), ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		assertRejected(() -> recruitment.cancelPurchasing("사유", CREATED), ErrorCode.RECRUITMENT_CANNOT_BE_CANCELLED);
		assertThat(recruitment.getStatus()).isEqualTo(status);
	}

	@Test
	void confirmsAndCompletesInTimeOrder() {
		recruitment.startPurchase(DEADLINE, true);
		Instant confirmed = DEADLINE.plusSeconds(600);
		Instant completed = confirmed.plusSeconds(600);

		recruitment.confirmPurchase(confirmed);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.PURCHASE_CONFIRMED);
		assertThat(recruitment.getConfirmedAt()).isEqualTo(confirmed);
		assertThat(recruitment.isPurchaseConfirmed()).isTrue();

		recruitment.complete(completed);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.COMPLETED);
		assertThat(recruitment.getCompletedAt()).isEqualTo(completed);
		assertThat(recruitment.isPurchaseConfirmed()).isTrue();
	}

	// 같은 시각은 순서를 어기지 않는다(V6 CHECK와 같음).
	@Test
	void allowsSameTimeForConsecutiveTransitions() {
		recruitment.startPurchase(DEADLINE, true);

		recruitment.confirmPurchase(DEADLINE);
		recruitment.complete(DEADLINE);

		assertThat(recruitment.getCompletedAt()).isEqualTo(DEADLINE);
	}

	// 보완 5, J5: 잠금 뒤의 서버 시각이 앞선 시각보다 이르면 불변식 위반이다. 상태를 바꾸지 않는다.
	@Test
	void rejectsTransitionsBeforePreviousTimes() {
		Instant started = DEADLINE.plusSeconds(600);
		recruitment.startPurchase(started, true);

		assertThatThrownBy(() -> recruitment.confirmPurchase(started.minusNanos(1000)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.PURCHASING);
		assertThat(recruitment.getConfirmedAt()).isNull();

		recruitment.confirmPurchase(started.plusSeconds(60));
		assertThatThrownBy(() -> recruitment.complete(started)).isInstanceOf(IllegalStateException.class);
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.PURCHASE_CONFIRMED);
		assertThat(recruitment.getCompletedAt()).isNull();
	}

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "OPEN", "CLOSED", "PURCHASING", "COMPLETED", "CANCELLED" })
	void requiresConfirmedPurchaseForCompletion(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.complete(CREATED), ErrorCode.PURCHASE_NOT_CONFIRMED);
		assertThat(recruitment.getStatus()).isEqualTo(status);
	}

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "OPEN", "CLOSED", "PURCHASE_CONFIRMED", "COMPLETED", "CANCELLED" })
	void requiresPurchasingForConfirmation(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.confirmPurchase(CREATED), ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		assertThat(recruitment.getStatus()).isEqualTo(status);
	}

	@Test
	void requiresOpenStateForUpdate() {
		recruitment.requireOpen(DEADLINE.minusSeconds(1));

		assertRejected(() -> recruitment.requireOpen(DEADLINE), ErrorCode.RECRUITMENT_NOT_OPEN);
	}

	private static void assertRejected(Runnable call, ErrorCode errorCode) {
		assertThatThrownBy(call::run).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(errorCode);
	}

}
