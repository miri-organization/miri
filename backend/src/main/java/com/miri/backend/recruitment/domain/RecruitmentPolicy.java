package com.miri.backend.recruitment.domain;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.regex.Pattern;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

/**
 * 모집 입력 규칙(모집 정책 2장, R1~R3, R7). 문자열 길이는 MySQL VARCHAR와 같이 코드 포인트 수로 센다.
 */
public final class RecruitmentPolicy {

	public static final int TITLE_MAX_LENGTH = 40;

	public static final int PICKUP_PLACE_MAX_LENGTH = 60;

	public static final int CANCEL_REASON_MAX_LENGTH = 200;

	/** 공지 길이(H3). V7의 VARCHAR(500)과 같다. */
	public static final int NOTICE_MAX_LENGTH = 500;

	/** 전체 메뉴 주문 수량 합계의 상한. 옵션 수량은 포함하지 않는다(R3). */
	public static final int MAX_QUANTITY_LIMIT = 30;

	public static final Duration DEADLINE_WINDOW = Duration.ofHours(24);

	public static final Duration RETURN_WINDOW = Duration.ofHours(24);

	/**
	 * C0·C1 제어 문자와 유니코드 줄 구분자(U+2028 LINE SEPARATOR, U+2029 PARAGRAPH SEPARATOR).
	 * 줄 구분자도 줄바꿈이므로 줄바꿈을 받지 않는 필드에서 거부한다(모집 정책 2장, Task 7-2).
	 */
	private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u2028\\u2029]");

	/** 줄바꿈 중 LF만 허용하는 필드(취소 사유)용. 유니코드 줄 구분자는 LF로 바꾸지 않고 거부한다. */
	private static final Pattern CONTROL_EXCEPT_LF = Pattern.compile("[\\x00-\\x09\\x0B-\\x1F\\x7F-\\x9F\\u2028\\u2029]");

	private RecruitmentPolicy() {
	}

	public static String title(String title) {
		return singleLine(title, TITLE_MAX_LENGTH, ErrorCode.INVALID_RECRUITMENT_TITLE);
	}

	public static String pickupPlace(String pickupPlace) {
		return singleLine(pickupPlace, PICKUP_PLACE_MAX_LENGTH, ErrorCode.INVALID_PICKUP_PLACE);
	}

	/** 줄바꿈(LF)만 허용하고 CRLF는 LF로 바꾼다. */
	public static String cancelReason(String reason) {
		return multiLine(reason, CANCEL_REASON_MAX_LENGTH, ErrorCode.INVALID_CANCEL_REASON);
	}

	/** 담당자 공지(H3). 줄바꿈 규칙은 취소 사유와 같다. */
	public static String notice(String body) {
		return multiLine(body, NOTICE_MAX_LENGTH, ErrorCode.INVALID_NOTICE);
	}

	public static int maxQuantity(int maxQuantity) {
		if (maxQuantity < 1 || maxQuantity > MAX_QUANTITY_LIMIT) {
			throw new BusinessException(ErrorCode.INVALID_MAX_QUANTITY);
		}
		return maxQuantity;
	}

	/**
	 * 저장 단위인 초로 자른다. 화면은 분 단위이며, 소수 초가 DB에서 반올림되어 메모리 값과 달라지는 것을 막는다.
	 */
	public static Instant truncate(Instant time) {
		return time.truncatedTo(ChronoUnit.SECONDS);
	}

	/** 마감 시각 < 복귀 시각 ≤ 마감 시각 + 24시간. 현재 시각과 무관하다. */
	public static void expectedReturn(Instant deadlineAt, Instant expectedReturnAt) {
		if (!expectedReturnAt.isAfter(deadlineAt) || expectedReturnAt.isAfter(deadlineAt.plus(RETURN_WINDOW))) {
			throw new BusinessException(ErrorCode.INVALID_EXPECTED_RETURN);
		}
	}

	/**
	 * 마감 이후의 복귀 시각 변경(H7, 논리 설계 Q3): 현재 시각 < 복귀 시각 ≤ 실제 마감 시각 + 24시간.
	 * 일찍 마감한 모집은 마감 시각 이전으로 복귀할 수 있으므로 마감 시각과 비교하지 않는다.
	 * 실제 마감 후 24시간이 지나면 범위를 만족하는 값이 없어 항상 거부된다(K3).
	 */
	public static void expectedReturnAfterClose(Instant actualClosedAt, Instant expectedReturnAt, Instant now) {
		if (!expectedReturnAt.isAfter(now) || expectedReturnAt.isAfter(actualClosedAt.plus(RETURN_WINDOW))) {
			throw new BusinessException(ErrorCode.INVALID_EXPECTED_RETURN);
		}
	}

	/** 현재 시각 < 마감 시각 ≤ 현재 시각 + 24시간. 수정에서는 잠금 뒤의 현재 시각으로 검사한다. */
	public static void deadline(Instant deadlineAt, Instant now) {
		if (!deadlineAt.isAfter(now) || deadlineAt.isAfter(now.plus(DEADLINE_WINDOW))) {
			throw new BusinessException(ErrorCode.INVALID_DEADLINE);
		}
	}

	private static String singleLine(String value, int maxLength, ErrorCode errorCode) {
		// strip()은 U+001C~U+001F와 U+2028·U+2029를 공백으로 보고 지우므로, 지우기 전에 거부한다.
		if (CONTROL.matcher(value).find()) {
			throw new BusinessException(errorCode);
		}
		return lengthChecked(value.strip(), maxLength, errorCode);
	}

	private static String multiLine(String value, int maxLength, ErrorCode errorCode) {
		String normalized = value.replace("\r\n", "\n");
		if (CONTROL_EXCEPT_LF.matcher(normalized).find()) {
			throw new BusinessException(errorCode);
		}
		return lengthChecked(normalized.strip(), maxLength, errorCode);
	}

	private static String lengthChecked(String value, int maxLength, ErrorCode errorCode) {
		int length = value.codePointCount(0, value.length());
		if (length < 1 || length > maxLength) {
			throw new BusinessException(errorCode);
		}
		return value;
	}

}
