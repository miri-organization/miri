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
 *
 * <p>취소는 PG의 잔액과 취소 이력을 흉내 낸다. 같은 멱등키의 재요청은 첫 응답을 그대로 돌려주고, 잔액보다 큰 취소는
 * {@code NOT_CANCELABLE_AMOUNT}다. 부분 취소 뒤에는 잔액이 0이 돼도 상태가 {@code PARTIAL_CANCELED}로 남는다(PoC P9).
 * 결제 키별로 {@link CancelBehavior}를 지정한다.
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

	/** 결제 키별 취소 동작. */
	public enum CancelBehavior {

		/** 취소한다. */
		SUCCEED,

		/** 취소 불가({@code NOT_CANCELABLE_PAYMENT})로 확정 실패한다. */
		REJECT,

		/** 한 번만 확정 실패하고 다음 요청(새 멱등키)은 정상 처리된다. */
		REJECT_ONCE,

		/** PG에서는 취소됐지만 응답이 유실된다(결과 미확정). 같은 키 재요청은 첫 응답을, 조회는 취소된 결제를 돌려준다. */
		SUCCEED_THEN_LOSE_RESPONSE,

		/** PG에 닿기 전에 타임아웃(결과 미확정). 다음 요청은 정상 처리된다. */
		TIMEOUT_BEFORE_CANCEL

	}

	/** 취소 호출 기록. {@code inTransaction}은 항상 false여야 한다. */
	public record CancelCall(String paymentKey, int amount, UUID idempotencyKey, boolean inTransaction) {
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

	private final Map<String, Boolean> partialCancelable = new ConcurrentHashMap<>();

	private final Map<String, CancelBehavior> cancelBehaviors = new ConcurrentHashMap<>();

	/** 멱등키별 첫 취소 응답. 같은 키 재요청은 이 응답을 그대로 받는다. */
	private final Map<UUID, CancelResult> cancelResponses = new ConcurrentHashMap<>();

	private final List<CancelCall> cancelCalls = new ArrayList<>();

	private int transactionSequence;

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

	/** 승인할 결제의 부분 취소 가능 여부(기본 true). 승인 전에 지정한다. */
	public void partialCancelable(String paymentKey, boolean cancelable) {
		partialCancelable.put(paymentKey, cancelable);
	}

	public void behaveOnCancel(String paymentKey, CancelBehavior behavior) {
		cancelBehaviors.put(paymentKey, behavior);
	}

	public synchronized List<CancelCall> cancelCalls() {
		return List.copyOf(cancelCalls);
	}

	/** PG에 기록된 결제(승인·취소 반영 상태). */
	public synchronized PgPayment pgPayment(String orderId) {
		return payments.get(orderId);
	}

	/** 구매자 인증만 된 결제를 PG에 둔다(승인 전 조회가 IN_PROGRESS를 돌려주게). */
	public void authenticate(String paymentKey, String orderId, int amount) {
		payments.putIfAbsent(orderId, payment(paymentKey, orderId, amount, PgPayment.IN_PROGRESS, null, true));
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
		partialCancelable.clear();
		cancelBehaviors.clear();
		cancelResponses.clear();
		cancelCalls.clear();
		transactionSequence = 0;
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

	@Override
	public synchronized CancelResult cancel(String paymentKey, int cancelAmount, String cancelReason,
			UUID idempotencyKey) {
		cancelCalls.add(new CancelCall(paymentKey, cancelAmount, idempotencyKey,
				TransactionSynchronizationManager.isActualTransactionActive()));
		CancelResult replay = cancelResponses.get(idempotencyKey);
		if (replay != null) {
			return replay;
		}
		CancelBehavior behavior = cancelBehaviors.getOrDefault(paymentKey, CancelBehavior.SUCCEED);
		if (behavior == CancelBehavior.TIMEOUT_BEFORE_CANCEL) {
			cancelBehaviors.put(paymentKey, CancelBehavior.SUCCEED);
			return new CancelResult.Unknown("NETWORK");
		}
		PgPayment payment = byPaymentKey(paymentKey);
		if (payment == null || !(payment.isDone() || payment.status().endsWith("CANCELED"))) {
			return remember(idempotencyKey, new CancelResult.Rejected("NOT_FOUND_PAYMENT"));
		}
		if (behavior == CancelBehavior.REJECT || behavior == CancelBehavior.REJECT_ONCE) {
			if (behavior == CancelBehavior.REJECT_ONCE) {
				cancelBehaviors.put(paymentKey, CancelBehavior.SUCCEED);
			}
			return remember(idempotencyKey, new CancelResult.Rejected("NOT_CANCELABLE_PAYMENT"));
		}
		if (cancelAmount < 1 || cancelAmount > payment.balanceAmount()) {
			// 토스 게이트웨이는 이 코드를 조회 확인이 필요한 결과 미확정으로 돌려준다.
			return new CancelResult.Unknown("NOT_CANCELABLE_AMOUNT");
		}
		if (!payment.partialCancelable() && cancelAmount < payment.balanceAmount()) {
			// MIRI는 부분 취소 불가 결제에 부분 취소를 요청하지 않는다(D7). 요청하면 확정 오류다.
			return remember(idempotencyKey, new CancelResult.Rejected("NOT_CANCELABLE_PAYMENT"));
		}
		List<PgPayment.PgCancel> cancels = new ArrayList<>(payment.cancels());
		cancels.add(new PgPayment.PgCancel("fake-tx-" + (++transactionSequence), cancelAmount, PgPayment.DONE,
				Instant.now(clock)));
		int balance = payment.balanceAmount() - cancelAmount;
		// PoC P9: 부분 취소 이력이 있으면 잔액이 0이 돼도 PARTIAL_CANCELED로 남는다.
		String status = balance == 0 && cancels.size() == 1 ? "CANCELED" : "PARTIAL_CANCELED";
		PgPayment canceled = new PgPayment(payment.paymentKey(), payment.orderId(), status, payment.totalAmount(),
				balance, payment.method(), payment.approvedAt(), payment.partialCancelable(), cancels);
		payments.put(payment.orderId(), canceled);
		CancelResult result = remember(idempotencyKey, new CancelResult.Canceled(canceled));
		return behavior == CancelBehavior.SUCCEED_THEN_LOSE_RESPONSE ? new CancelResult.Unknown("NETWORK") : result;
	}

	@Override
	public synchronized LookupResult findByPaymentKey(String paymentKey) {
		lookups++;
		if (lookupUnavailable) {
			return new LookupResult.Unknown("NETWORK");
		}
		PgPayment payment = byPaymentKey(paymentKey);
		return payment == null ? new LookupResult.NotFound() : new LookupResult.Found(payment);
	}

	private @org.jspecify.annotations.Nullable PgPayment byPaymentKey(String paymentKey) {
		return payments.values().stream().filter(payment -> payment.paymentKey().equals(paymentKey)).findFirst()
				.orElse(null);
	}

	private CancelResult remember(UUID idempotencyKey, CancelResult result) {
		cancelResponses.put(idempotencyKey, result);
		return result;
	}

	private PgPayment approve(String paymentKey, String orderId, int amount, UUID idempotencyKey) {
		PgPayment approved = payment(paymentKey, orderId, amount, PgPayment.DONE, Instant.now(clock),
				partialCancelable.getOrDefault(paymentKey, true));
		payments.put(orderId, approved);
		approvedKeys.put(orderId, idempotencyKey);
		return approved;
	}

	private static PgPayment payment(String paymentKey, String orderId, int amount, String status,
			@org.jspecify.annotations.Nullable Instant approvedAt, boolean partialCancelable) {
		return new PgPayment(paymentKey, orderId, status, amount, amount, "간편결제", approvedAt, partialCancelable,
				List.of());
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
