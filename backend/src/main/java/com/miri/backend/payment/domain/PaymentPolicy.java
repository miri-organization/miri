package com.miri.backend.payment.domain;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;

/**
 * 결제 정책의 순수 규칙(결제 정책 3장). DB나 PG에 의존하지 않는다.
 */
public final class PaymentPolicy {

	/** 토스페이먼츠 카드 최소 결제 금액. 테스트 환경 PG는 이 값을 강제하지 않았으므로 서버가 검증한다(D15, PoC P12). */
	public static final int MIN_AMOUNT = 100;

	/** 요청 금액 상한(G9)과 같다. */
	public static final int MAX_AMOUNT = 1_000_000;

	/** 결제 준비 후 이 시간이 지나면 READY 시도는 만료로 계산한다(저장하지 않음). */
	public static final Duration READY_TTL = Duration.ofMinutes(30);

	/** 결제 필수 모집에서 구매 시작 시 미결제자 품목에 기록하는 미구매 사유(D4). */
	public static final String UNPAID_SHORTAGE_REASON = "결제 미완료";

	private static final String ORDER_ID_PREFIX = "miri-";

	private static final SecureRandom RANDOM = new SecureRandom();

	private PaymentPolicy() {
	}

	/** 서버가 계산한 예상 금액을 결제 금액으로 확정한다. 범위 밖이면 결제 준비를 거부한다. */
	public static int requireAmount(long expectedAmount) {
		if (expectedAmount < MIN_AMOUNT || expectedAmount > MAX_AMOUNT) {
			throw new BusinessException(ErrorCode.PAYMENT_AMOUNT_OUT_OF_RANGE);
		}
		return (int) expectedAmount;
	}

	/**
	 * PG 주문번호. 회원 정보를 넣지 않고 128비트 난수를 base64url로 붙인다. 토스 규칙(6~64자, 영문·숫자·-·_·=)을 만족한다.
	 */
	public static String newOrderId() {
		byte[] random = new byte[16];
		RANDOM.nextBytes(random);
		return ORDER_ID_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(random);
	}

	/**
	 * 결제 준비 시점의 주문 지문. 품목 순서와 옵션 순서에 무관하며 메뉴, 옵션, 수량, 한 잔 가격 중 하나라도 바뀌면 달라진다.
	 * 결제 준비 후 다른 탭에서 주문을 바꾼 경우를 승인 전에 거부하는 데 쓴다.
	 */
	public static byte[] orderFingerprint(Collection<OrderItem> items) {
		String canonical = items.stream().map(PaymentPolicy::line).sorted().collect(Collectors.joining("\n"));
		try {
			return MessageDigest.getInstance("SHA-256").digest(canonical.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is required", ex);
		}
	}

	private static String line(OrderItem item) {
		List<Long> optionIds = item.getOptions().stream().map(OrderItemOption::getMenuOptionId)
				.sorted(Comparator.naturalOrder()).toList();
		return item.getMenu().getId() + ":" + optionIds + ":" + item.getQuantity() + ":" + item.getUnitPrice();
	}

}
