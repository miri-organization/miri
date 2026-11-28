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

	// ── 공지와 복귀 시각 (Task 7-2) ──

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "OPEN", "CLOSED", "PURCHASING", "PURCHASE_CONFIRMED" })
	void updatesNoticeBeforeEnd(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		recruitment.updateNotice("공지", CREATED);
		recruitment.updateNotice("공지", CREATED.plusSeconds(60));

		assertThat(recruitment.getNoticeBody()).isEqualTo("공지");
		// K6: 같은 내용이어도 수정 시각을 갱신한다.
		assertThat(recruitment.getNoticeUpdatedAt()).isEqualTo(CREATED.plusSeconds(60));
	}

	@ParameterizedTest
	@EnumSource(value = RecruitmentStatus.class, names = { "COMPLETED", "CANCELLED" })
	void rejectsNoticeAndReturnChangeAfterEnd(RecruitmentStatus status) {
		ReflectionTestUtils.setField(recruitment, "status", status);

		assertRejected(() -> recruitment.updateNotice("공지", CREATED), ErrorCode.RECRUITMENT_ENDED);
		assertRejected(() -> recruitment.changeExpectedReturn(DEADLINE.plusSeconds(60), CREATED),
				ErrorCode.RECRUITMENT_ENDED);
		assertThat(recruitment.getNoticeBody()).isNull();
		assertThat(recruitment.getExpectedReturnAt()).isEqualTo(DEADLINE.plusSeconds(1800));
	}

	// OPEN은 수정 API와 같은 R2 규칙이다.
	@Test
	void changesReturnBeforeDeadlineWithOpenRule() {
		recruitment.changeExpectedReturn(DEADLINE.plusSeconds(1), CREATED);
		assertThat(recruitment.getExpectedReturnAt()).isEqualTo(DEADLINE.plusSeconds(1));

		assertRejected(() -> recruitment.changeExpectedReturn(DEADLINE, CREATED), ErrorCode.INVALID_EXPECTED_RETURN);
	}

	// 수동 마감은 closed_at이 실제 마감 시각이다. 마감 시각보다 이른 복귀도 현재 이후면 허용한다(Q3).
	@Test
	void changesReturnAfterManualCloseFromClosedAt() {
		Instant closed = CREATED.plusSeconds(60);
		recruitment.close(closed);
		Instant now = closed.plusSeconds(60);

		recruitment.changeExpectedReturn(now.plusSeconds(1), now);
		assertThat(recruitment.getExpectedReturnAt()).isBefore(DEADLINE);
		recruitment.changeExpectedReturn(closed.plus(java.time.Duration.ofHours(24)), now);

		assertRejected(() -> recruitment.changeExpectedReturn(closed.plus(java.time.Duration.ofHours(24)).plusSeconds(1),
				now), ErrorCode.INVALID_EXPECTED_RETURN);
		assertRejected(() -> recruitment.changeExpectedReturn(now, now), ErrorCode.INVALID_EXPECTED_RETURN);
	}

	// 시간 마감은 closed_at이 NULL이므로 deadline_at이 실제 마감 시각이다. 상태 전이가 아니므로 마감을 기록하지 않는다.
	@Test
	void changesReturnAfterTimeCloseFromDeadline() {
		Instant now = DEADLINE.plusSeconds(60);

		recruitment.changeExpectedReturn(DEADLINE.plus(java.time.Duration.ofHours(24)), now);

		assertThat(recruitment.getExpectedReturnAt()).isEqualTo(DEADLINE.plus(java.time.Duration.ofHours(24)));
		assertThat(recruitment.getStatus()).isEqualTo(RecruitmentStatus.OPEN);
		assertThat(recruitment.getClosedAt()).isNull();
		assertRejected(() -> recruitment.changeExpectedReturn(DEADLINE.plus(java.time.Duration.ofHours(24)).plusSeconds(1),
				now), ErrorCode.INVALID_EXPECTED_RETURN);
	}

	// 보완: 실제 마감 후 24시간이 지나면 변경할 수 없다.
	@Test
	void rejectsReturnChangeAfterWindow() {
		Instant now = DEADLINE.plus(java.time.Duration.ofHours(24));

		assertRejected(() -> recruitment.changeExpectedReturn(now.plusSeconds(60), now), ErrorCode.INVALID_EXPECTED_RETURN);
		assertThat(recruitment.getExpectedReturnAt()).isEqualTo(DEADLINE.plusSeconds(1800));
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
