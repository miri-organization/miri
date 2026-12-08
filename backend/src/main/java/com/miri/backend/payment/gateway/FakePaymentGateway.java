package com.miri.backend.payment.gateway;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.miri.backend.payment.domain.PaymentProvider;

/**
 * 실제 PG를 호출하지 않는 결제 공급자(D12). 자동 테스트와 장애 주입에 쓴다.
 *
 * <p>토스의 멱등키 동작을 흉내 낸다: 같은 주문·같은 키의 재요청은 PG에서 실제로 처리된 결과를 돌려주고, 승인된 주문을 다른 키로
 * 다시 승인하면 {@code ALREADY_PROCESSED_PAYMENT}다. 같은 키의 요청이 아직 처리 중이면 두 번째 요청은 기다리지 않고
 * {@code IDEMPOTENT_REQUEST_PROCESSING}(결과 미확정)을 받는다. 결제 키별로 {@link Behavior}를 지정해 거절, 응답 유실,
 * 타임아웃을 재현한다.
 */
public class FakePaymentGateway implements PaymentGateway {

	/** 결제 키별 승인 동작. */
	public enum Behavior {

		/** 승인한다. */
		APPROVE,

		/** 카드 거절({@code REJECT_CARD_PAYMENT})로 확정 실패한다. */
		REJECT,

		/** 승인 기한 만료({@code NOT_FOUND_PAYMENT_SESSION})로 확정 실패한다. */
		SESSION_EXPIRED,

		/** PG에서는 승인됐지만 응답이 유실된다(결과 미확정). 이후 조회·같은 키 재요청은 승인 결과를 돌려준다. */
		APPROVE_THEN_LOSE_RESPONSE,

		/** PG에 닿기 전에 타임아웃(결과 미확정). PG 결제는 인증만 된 상태(IN_PROGRESS)로 남는다. */
		TIMEOUT_BEFORE_APPROVAL,

		/** {@link #release(String)}를 부를 때까지 응답을 멈춘 뒤 승인한다. 동시성 테스트용이다. */
		BLOCK_THEN_APPROVE

	}

	/**
	 * 승인 호출 기록.
	 *
	 * @param inTransaction 호출 시점에 DB 트랜잭션이 열려 있었는지. 결제 정책 7장에 따라 항상 false여야 한다
	 */
	public record ConfirmCall(String paymentKey, String orderId, int amount, UUID idempotencyKey,
			boolean inTransaction) {
	}

	private final Clock clock;

	private final Map<String, Behavior> behaviors = new ConcurrentHashMap<>();

	private final Map<String, CountDownLatch> blocks = new ConcurrentHashMap<>();

	private final Map<String, CountDownLatch> entered = new ConcurrentHashMap<>();

	/** 주문번호별 PG 상태. 인증만 된 결제는 {@link PgPayment#IN_PROGRESS}, 승인되면 DONE. */
	private final Map<String, PgPayment> payments = new ConcurrentHashMap<>();

	/** 승인을 처리한 멱등키(주문번호별). */
	private final Map<String, UUID> approvedKeys = new ConcurrentHashMap<>();

	/** 처리 중인 승인 요청의 멱등키(주문번호별). */
	private final Map<String, UUID> inFlight = new ConcurrentHashMap<>();

	private final List<ConfirmCall> calls = new ArrayList<>();

	private volatile boolean lookupUnavailable;

	private volatile int lookups;

	public FakePaymentGateway(Clock clock) {
		this.clock = clock;
	}

	@Override
	public PaymentProvider provider() {
		return PaymentProvider.FAKE;
	}

	public void behave(String paymentKey, Behavior behavior) {
		behaviors.put(paymentKey, behavior);
		if (behavior == Behavior.BLOCK_THEN_APPROVE) {
			blocks.put(paymentKey, new CountDownLatch(1));
			entered.put(paymentKey, new CountDownLatch(1));
		}
	}

	/** 구매자 인증만 된 결제를 PG에 둔다(승인 전 조회가 IN_PROGRESS를 돌려주게). */
	public void authenticate(String paymentKey, String orderId, int amount) {
		payments.putIfAbsent(orderId, payment(paymentKey, orderId, amount, PgPayment.IN_PROGRESS, null));
	}

	/** {@link Behavior#BLOCK_THEN_APPROVE} 호출이 PG 단계에 들어왔을 때까지 기다린다. */
	public boolean awaitEntered(String paymentKey, long seconds) throws InterruptedException {
		return entered.get(paymentKey).await(seconds, TimeUnit.SECONDS);
	}

	public void release(String paymentKey) {
		blocks.get(paymentKey).countDown();
	}

	public void lookupUnavailable(boolean unavailable) {
		this.lookupUnavailable = unavailable;
	}

	public int lookups() {
		return lookups;
	}

	public synchronized List<ConfirmCall> calls() {
		return List.copyOf(calls);
	}

	public synchronized void reset() {
		behaviors.clear();
		blocks.values().forEach(CountDownLatch::countDown);
		blocks.clear();
		entered.clear();
		payments.clear();
		approvedKeys.clear();
		inFlight.clear();
		calls.clear();
		lookupUnavailable = false;
		lookups = 0;
	}

	@Override
	public ConfirmResult confirm(String paymentKey, String orderId, int amount, UUID idempotencyKey) {
		synchronized (this) {
			calls.add(new ConfirmCall(paymentKey, orderId, amount, idempotencyKey,
					TransactionSynchronizationManager.isActualTransactionActive()));
			if (inFlight.putIfAbsent(orderId, idempotencyKey) != null) {
				// 토스: 같은 멱등키의 앞선 요청이 처리 중이면 409 IDEMPOTENT_REQUEST_PROCESSING(결과 미확정).
				return new ConfirmResult.Unknown("IDEMPOTENT_REQUEST_PROCESSING");
			}
		}
		try {
			return process(paymentKey, orderId, amount, idempotencyKey);
		}
		finally {
			inFlight.remove(orderId);
		}
	}

	private ConfirmResult process(String paymentKey, String orderId, int amount, UUID idempotencyKey) {
		Behavior behavior = behaviors.getOrDefault(paymentKey, Behavior.APPROVE);
		if (behavior == Behavior.BLOCK_THEN_APPROVE) {
			entered.get(paymentKey).countDown();
			awaitRelease(paymentKey);
		}
		synchronized (this) {
			UUID approvedKey = approvedKeys.get(orderId);
			if (approvedKey != null) {
				return approvedKey.equals(idempotencyKey) ? new ConfirmResult.Approved(payments.get(orderId))
						: new ConfirmResult.AlreadyProcessed();
			}
			authenticate(paymentKey, orderId, amount);
			return switch (behavior) {
				case REJECT -> new ConfirmResult.Rejected("REJECT_CARD_PAYMENT");
				case SESSION_EXPIRED -> new ConfirmResult.Rejected("NOT_FOUND_PAYMENT_SESSION");
				case TIMEOUT_BEFORE_APPROVAL -> {
					// 다음 재요청은 정상 승인되도록 한 번만 실패한다.
					behaviors.put(paymentKey, Behavior.APPROVE);
					yield new ConfirmResult.Unknown("NETWORK");
				}
				case APPROVE_THEN_LOSE_RESPONSE -> {
					approve(paymentKey, orderId, amount, idempotencyKey);
					yield new ConfirmResult.Unknown("NETWORK");
				}
				case APPROVE, BLOCK_THEN_APPROVE -> new ConfirmResult.Approved(
						approve(paymentKey, orderId, amount, idempotencyKey));
			};
		}
	}

	@Override
	public LookupResult findByOrderId(String orderId) {
		lookups++;
		if (lookupUnavailable) {
			return new LookupResult.Unknown("NETWORK");
		}
		PgPayment payment = payments.get(orderId);
		return payment == null ? new LookupResult.NotFound() : new LookupResult.Found(payment);
	}

	private PgPayment approve(String paymentKey, String orderId, int amount, UUID idempotencyKey) {
		PgPayment approved = payment(paymentKey, orderId, amount, PgPayment.DONE, Instant.now(clock));
		payments.put(orderId, approved);
		approvedKeys.put(orderId, idempotencyKey);
		return approved;
	}

	private static PgPayment payment(String paymentKey, String orderId, int amount, String status,
			Instant approvedAt) {
		return new PgPayment(paymentKey, orderId, status, amount, amount, "간편결제", approvedAt, true);
	}

	private void awaitRelease(String paymentKey) {
		try {
			if (!blocks.get(paymentKey).await(30, TimeUnit.SECONDS)) {
				throw new IllegalStateException("fake gateway was not released");
			}
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

}
