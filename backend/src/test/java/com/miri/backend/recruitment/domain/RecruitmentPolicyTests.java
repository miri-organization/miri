package com.miri.backend.recruitment.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

class RecruitmentPolicyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	@Test
	void stripsTitleAndCountsCodePoints() {
		assertThat(RecruitmentPolicy.title("  세미나 끝나고  커피  ")).isEqualTo("세미나 끝나고  커피");
		assertThat(RecruitmentPolicy.title("가")).isEqualTo("가");
		// 이모지는 String.length()로 2지만 1자로 센다.
		assertThat(RecruitmentPolicy.title("☕".repeat(40))).hasSize(40);
		assertThat(RecruitmentPolicy.title("😀".repeat(40))).hasSize(80);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "　", "가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가가",
			"제목\t탭", "\u001C제목", "제목\u0085", "줄\n바꿈" })
	void rejectsInvalidTitle(String title) {
		assertRejected(() -> RecruitmentPolicy.title(title), ErrorCode.INVALID_RECRUITMENT_TITLE);
	}

	@Test
	void appliesPickupPlaceLength() {
		assertThat(RecruitmentPolicy.pickupPlace("가".repeat(60))).hasSize(60);
		assertRejected(() -> RecruitmentPolicy.pickupPlace("가".repeat(61)), ErrorCode.INVALID_PICKUP_PLACE);
		assertRejected(() -> RecruitmentPolicy.pickupPlace(" "), ErrorCode.INVALID_PICKUP_PLACE);
		assertRejected(() -> RecruitmentPolicy.pickupPlace("장소\u007F"), ErrorCode.INVALID_PICKUP_PLACE);
	}

	@Test
	void allowsOnlyLineFeedInCancelReason() {
		assertThat(RecruitmentPolicy.cancelReason(" 카페 휴무\r\n다음에 다시 열게요 ")).isEqualTo("카페 휴무\n다음에 다시 열게요");
		assertThat(RecruitmentPolicy.cancelReason("가".repeat(200))).hasSize(200);
		assertRejected(() -> RecruitmentPolicy.cancelReason("가".repeat(201)), ErrorCode.INVALID_CANCEL_REASON);
		assertRejected(() -> RecruitmentPolicy.cancelReason("\n \n"), ErrorCode.INVALID_CANCEL_REASON);
		assertRejected(() -> RecruitmentPolicy.cancelReason("사유\t탭"), ErrorCode.INVALID_CANCEL_REASON);
		assertRejected(() -> RecruitmentPolicy.cancelReason("사유\r"), ErrorCode.INVALID_CANCEL_REASON);
	}

	// Task 7-2: U+2028·U+2029도 줄바꿈이다. 앞뒤에 있으면 strip()이 지우므로 공백 제거 전에 거부한다.
	@ParameterizedTest
	@ValueSource(strings = { "제목\u2028줄", "제목\u2029문단", "\u2028제목", "제목\u2029" })
	void rejectsUnicodeLineSeparatorsInSingleLineFields(String value) {
		assertRejected(() -> RecruitmentPolicy.title(value), ErrorCode.INVALID_RECRUITMENT_TITLE);
		assertRejected(() -> RecruitmentPolicy.pickupPlace(value), ErrorCode.INVALID_PICKUP_PLACE);
	}

	// 취소 사유는 줄바꿈 중 LF만 허용한다(R7). 유니코드 줄 구분자는 LF로 바꾸지 않고 거부한다.
	@ParameterizedTest
	@ValueSource(strings = { "사유\u2028줄", "사유\u2029문단", "\u2028사유", "사유\u2029" })
	void rejectsUnicodeLineSeparatorsInCancelReason(String value) {
		assertRejected(() -> RecruitmentPolicy.cancelReason(value), ErrorCode.INVALID_CANCEL_REASON);
	}

	// H3: 공지는 1~500자이고 줄바꿈 규칙은 취소 사유와 같다.
	@Test
	void appliesNoticeRules() {
		assertThat(RecruitmentPolicy.notice(" 10분 늦어요\r\n2층 로비로 와 주세요 ")).isEqualTo("10분 늦어요\n2층 로비로 와 주세요");
		assertThat(RecruitmentPolicy.notice("가".repeat(500))).hasSize(500);
		assertThat(RecruitmentPolicy.notice("☕".repeat(500))).hasSize(500);
		assertRejected(() -> RecruitmentPolicy.notice("가".repeat(501)), ErrorCode.INVALID_NOTICE);
	}

	@ParameterizedTest
	@ValueSource(strings = { "", "   ", "\n \n", "공지\t탭", "공지\r", "\u001C공지", "공지\u0085", "공지\u2028줄", "\u2029공지" })
	void rejectsInvalidNotice(String body) {
		assertRejected(() -> RecruitmentPolicy.notice(body), ErrorCode.INVALID_NOTICE);
	}

	// H7: 마감 이후는 현재 시각 < 복귀 시각 ≤ 실제 마감 시각 + 24시간. 마감 시각 이전 복귀도 허용한다(Q3).
	@Test
	void appliesExpectedReturnAfterCloseBoundaries() {
		Instant closed = NOW.minusSeconds(600);
		RecruitmentPolicy.expectedReturnAfterClose(closed, NOW.plusSeconds(1), NOW);
		RecruitmentPolicy.expectedReturnAfterClose(closed, closed.plus(Duration.ofHours(24)), NOW);
		assertRejected(() -> RecruitmentPolicy.expectedReturnAfterClose(closed, NOW, NOW),
				ErrorCode.INVALID_EXPECTED_RETURN);
		assertRejected(() -> RecruitmentPolicy.expectedReturnAfterClose(closed,
				closed.plus(Duration.ofHours(24)).plusSeconds(1), NOW), ErrorCode.INVALID_EXPECTED_RETURN);
	}

	// K3: 실제 마감 후 24시간이 지나면 범위를 만족하는 값이 없다.
	@Test
	void rejectsAnyReturnChangeAfterWindow() {
		Instant closed = NOW.minus(Duration.ofHours(24));
		assertRejected(() -> RecruitmentPolicy.expectedReturnAfterClose(closed, NOW.plusSeconds(1), NOW),
				ErrorCode.INVALID_EXPECTED_RETURN);
		assertRejected(() -> RecruitmentPolicy.expectedReturnAfterClose(closed, closed.plus(Duration.ofHours(24)), NOW),
				ErrorCode.INVALID_EXPECTED_RETURN);
	}

	@Test
	void appliesMaxQuantityBoundaries() {
		assertThat(RecruitmentPolicy.maxQuantity(1)).isEqualTo(1);
		assertThat(RecruitmentPolicy.maxQuantity(30)).isEqualTo(30);
		assertRejected(() -> RecruitmentPolicy.maxQuantity(0), ErrorCode.INVALID_MAX_QUANTITY);
		assertRejected(() -> RecruitmentPolicy.maxQuantity(31), ErrorCode.INVALID_MAX_QUANTITY);
	}

	// 현재 시각 < 마감 시각 ≤ 현재 시각 + 24시간 (R2)
	@Test
	void appliesDeadlineBoundaries() {
		RecruitmentPolicy.deadline(NOW.plusSeconds(1), NOW);
		RecruitmentPolicy.deadline(NOW.plus(Duration.ofHours(24)), NOW);
		assertRejected(() -> RecruitmentPolicy.deadline(NOW, NOW), ErrorCode.INVALID_DEADLINE);
		assertRejected(() -> RecruitmentPolicy.deadline(NOW.minusSeconds(1), NOW), ErrorCode.INVALID_DEADLINE);
		assertRejected(() -> RecruitmentPolicy.deadline(NOW.plus(Duration.ofHours(24)).plusSeconds(1), NOW),
				ErrorCode.INVALID_DEADLINE);
	}

	// 마감 시각 < 복귀 시각 ≤ 마감 시각 + 24시간 (R2)
	@Test
	void appliesExpectedReturnBoundaries() {
		Instant deadline = NOW.plusSeconds(1800);
		RecruitmentPolicy.expectedReturn(deadline, deadline.plusSeconds(1));
		RecruitmentPolicy.expectedReturn(deadline, deadline.plus(Duration.ofHours(24)));
		assertRejected(() -> RecruitmentPolicy.expectedReturn(deadline, deadline), ErrorCode.INVALID_EXPECTED_RETURN);
		assertRejected(() -> RecruitmentPolicy.expectedReturn(deadline, deadline.plus(Duration.ofHours(24)).plusSeconds(1)),
				ErrorCode.INVALID_EXPECTED_RETURN);
	}

	@Test
	void truncatesToSeconds() {
		assertThat(RecruitmentPolicy.truncate(Instant.parse("2026-12-01T05:20:00.999999Z")))
				.isEqualTo(Instant.parse("2026-12-01T05:20:00Z"));
	}

	private static void assertRejected(Runnable call, ErrorCode errorCode) {
		assertThatThrownBy(call::run).isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(errorCode);
	}

}
