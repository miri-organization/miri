package com.miri.backend.purchase.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.recruitment.domain.RecruitmentPolicy;

/**
 * DB 없이 판단하는 실제 구매 수량 저장 요청 규칙(구매 정책 4.3의 3단계). 모집글을 잠그기 전에 검사한다.
 * 문자열 길이는 MySQL VARCHAR와 같이 코드 포인트 수로 센다.
 */
public final class PurchaseRequestPolicy {

	/** 모집의 품목 수량 합이 정원 상한(R3) 이하이고 품목 수량이 1 이상이므로 품목은 이 수를 넘지 않는다. */
	public static final int MAX_LINES = RecruitmentPolicy.MAX_QUANTITY_LIMIT;

	public static final int SHORTAGE_REASON_MAX_LENGTH = 100;

	/** 요청 금액 상한(G9). V6의 ck_participation_requested_amount와 같다. */
	public static final int MAX_REQUESTED_AMOUNT = 1_000_000;

	/** C0·C1 제어 문자와 유니코드 줄 구분자(U+2028 LINE SEPARATOR, U+2029 PARAGRAPH SEPARATOR). G7의 줄바꿈 금지(Task 6-3). */
	private static final Pattern CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F-\\x9F\\u2028\\u2029]");

	private PurchaseRequestPolicy() {
	}

	/** 사유를 정리한 줄을 돌려준다. 주문 수량 상한과 품목 소속은 잠금 뒤에 검사한다. */
	public static List<PurchaseLine> validate(List<PurchaseLine> lines) {
		if (lines.isEmpty() || lines.size() > MAX_LINES) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		Set<Long> ids = new HashSet<>();
		for (PurchaseLine line : lines) {
			if (!ids.add(line.orderItemId())) {
				throw new BusinessException(ErrorCode.INVALID_INPUT);
			}
		}
		return lines.stream().map(PurchaseRequestPolicy::normalized).toList();
	}

	/** 참여 수 1~30, 같은 참여 두 번 불가(J1), 금액 0~1,000,000(G9). null(자동 계산으로 되돌리기)은 범위 검사를 하지 않는다. */
	public static List<AmountLine> validateAmounts(List<AmountLine> lines) {
		if (lines.isEmpty() || lines.size() > MAX_LINES) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		Set<Long> ids = new HashSet<>();
		for (AmountLine line : lines) {
			if (!ids.add(line.participationId())) {
				throw new BusinessException(ErrorCode.INVALID_INPUT);
			}
		}
		for (AmountLine line : lines) {
			Integer amount = line.requestedAmount();
			if (amount != null && (amount < 0 || amount > MAX_REQUESTED_AMOUNT)) {
				throw new BusinessException(ErrorCode.INVALID_REQUESTED_AMOUNT);
			}
		}
		return lines;
	}

	/** 앞뒤 공백 제거 후 1~100자, 줄바꿈과 제어 문자 불가(G7). null은 사유 없음이다. 빈 문자열은 거부한다(I3). */
	public static @Nullable String shortageReason(@Nullable String reason) {
		if (reason == null) {
			return null;
		}
		// strip()은 U+001C~U+001F와 U+2028·U+2029를 공백으로 보고 지우므로, 지우기 전에 거부한다.
		if (CONTROL.matcher(reason).find()) {
			throw new BusinessException(ErrorCode.INVALID_SHORTAGE_REASON);
		}
		String stripped = reason.strip();
		int length = stripped.codePointCount(0, stripped.length());
		if (length < 1 || length > SHORTAGE_REASON_MAX_LENGTH) {
			throw new BusinessException(ErrorCode.INVALID_SHORTAGE_REASON);
		}
		return stripped;
	}

	private static PurchaseLine normalized(PurchaseLine line) {
		if (line.actualQuantity() < 0) {
			throw new BusinessException(ErrorCode.INVALID_ACTUAL_QUANTITY);
		}
		return new PurchaseLine(line.orderItemId(), line.actualQuantity(), shortageReason(line.shortageReason()));
	}

}
