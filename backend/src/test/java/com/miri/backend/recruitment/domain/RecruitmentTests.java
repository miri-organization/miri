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
	void requiresOpenStateForUpdate() {
		recruitment.requireOpen(DEADLINE.minusSeconds(1));

		assertRejected(() -> recruitment.requireOpen(DEADLINE), ErrorCode.RECRUITMENT_NOT_OPEN);
	}

	private static void assertRejected(Runnable call, ErrorCode errorCode) {
		assertThatThrownBy(call::run).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(errorCode);
	}

}
