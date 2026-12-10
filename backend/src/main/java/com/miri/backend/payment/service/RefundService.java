package com.miri.backend.payment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentCancelStatus;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.gateway.CancelResult;
import com.miri.backend.payment.gateway.LookupResult;
import com.miri.backend.payment.gateway.PaymentGateway;
import com.miri.backend.payment.gateway.PgPayment;
import com.miri.backend.payment.repository.PaymentCancelRepository;
import com.miri.backend.payment.repository.SettlementRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 예약된 환불의 실행(설계서 5.2, 8.4). 환불 예약은 호출한 쪽의 트랜잭션에서 이미 커밋돼 있어야 한다.
 *
 * <p>환불 하나마다 (1) 짧은 읽기 트랜잭션으로 요청 내용을 읽고 (2) 트랜잭션 밖에서 저장된 멱등키로 PG 취소를 호출한 뒤 (3) 그 환불 행과
 * 결제 누계만 바꾸는 독립 트랜잭션(모집글 행 잠금)으로 반영한다. 한 환불의 실패나 예외가 다른 환불의 완료를 되돌리지 않는다.
 *
 * <p>완료 판정(D20): PG 상태값이 아니라 응답·조회의 {@code balanceAmount}와 {@code cancels[]}로 판정한다. 응답이 판정에 맞지 않거나
 * 결과를 모르면 결제 조회로 확인하고, 그래도 판단할 수 없으면 PENDING을 유지한다. 잔액 불일치만으로 FAILED로 바꾸거나 새 멱등키를
 * 만들지 않는다. FAILED는 PG의 확정 오류 응답을 받았을 때만이다.
 */
@Service
@RequiredArgsConstructor
public class RefundService {

	private static final Logger log = LoggerFactory.getLogger(RefundService.class);

	static final String BALANCE_MISMATCH = "BALANCE_MISMATCH";

	private static final Set<PaymentCancelStatus> ACTIVE = EnumSet.of(PaymentCancelStatus.PENDING,
			PaymentCancelStatus.DONE);

	private final RecruitmentRepository recruitmentRepository;

	private final PaymentCancelRepository paymentCancelRepository;

	private final SettlementRepository settlementRepository;

	private final PaymentGateway paymentGateway;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	/**
	 * 환불들을 순서대로 실행하고 환불별 최종 상태를 돌려준다. 실행 중 새로 예약된 환불(모집 취소 뒤 참여자 취소가 확정 실패해 다시 생긴
	 * 잔액)도 이어서 실행한다. 호출자는 DB 트랜잭션 밖에 있어야 한다. 빈 목록이면 아무것도 하지 않는다.
	 */
	public Map<Long, PaymentCancelStatus> execute(Long recruitmentId, List<Long> cancelIds) {
		Map<Long, PaymentCancelStatus> results = new LinkedHashMap<>();
		if (cancelIds.isEmpty()) {
			return results;
		}
		Deque<Long> queue = new ArrayDeque<>(cancelIds);
		while (!queue.isEmpty()) {
			Long cancelId = queue.poll();
			if (results.containsKey(cancelId)) {
				continue;
			}
			Outcome outcome = executeOne(recruitmentId, cancelId);
			results.put(cancelId, outcome.status());
			queue.addAll(outcome.followUps());
		}
		return results;
	}

	private Outcome executeOne(Long recruitmentId, Long cancelId) {
		Claim claim = transactionTemplate.execute(status -> claim(cancelId));
		if (claim.current() != PaymentCancelStatus.PENDING || claim.skipped()) {
			return new Outcome(claim.current(), List.of());
		}
		Assert.state(!TransactionSynchronizationManager.isActualTransactionActive(),
				"payment gateway must not be called inside a database transaction");
		CancelResult result = paymentGateway.cancel(claim.paymentKey(), claim.amount(), claim.reasonText(),
				claim.idempotencyKey());
		Verdict verdict = judge(claim, result);
		return transactionTemplate.execute(status -> apply(recruitmentId, cancelId, verdict));
	}

	private Claim claim(Long cancelId) {
		PaymentCancel cancel = paymentCancelRepository.findById(cancelId).orElseThrow();
		if (!cancel.isPending()) {
			return Claim.settled(cancel.getStatus());
		}
		Payment payment = cancel.getPayment();
		if (payment.getProvider() != paymentGateway.provider()) {
			// 공급자 일치 규칙(결제 정책 7장): 다른 공급자의 결제는 호출하지 않고 PENDING으로 둔다. 진입 API가 미리 503으로 막는다.
			log.warn("Refund skipped for provider mismatch cancelId={} stored={} configured={}", cancelId,
					payment.getProvider(), paymentGateway.provider());
			return Claim.skip();
		}
		Set<String> knownTransactions = paymentCancelRepository.findByPaymentIdOrderById(payment.getId()).stream()
				.filter(PaymentCancel::isDone).map(PaymentCancel::getTransactionKey).collect(Collectors.toSet());
		return new Claim(PaymentCancelStatus.PENDING, false, payment.getPaymentKey(), payment.getAmount(),
				payment.getRefundedAmount(), cancel.getAmount(), cancel.getIdempotencyKey(),
				reasonText(cancel.getReasonType()), knownTransactions);
	}

	/** PG 결과를 완료·실패·미확정으로 판정한다. 트랜잭션 밖에서 실행되며 필요하면 결제를 조회한다. */
	private Verdict judge(Claim claim, CancelResult result) {
		return switch (result) {
			case CancelResult.Canceled(PgPayment pg) -> fromResponse(claim, pg)
					.orElseGet(() -> fromLookup(claim, "RESPONSE_UNMATCHED"));
			case CancelResult.Rejected(String code) -> new Verdict.Failed(code);
			case CancelResult.Unknown(String reason) -> fromLookup(claim, reason);
		};
	}

	/** 응답의 취소 이력에 DB에 없는 이 금액의 완료 건이 있고, 잔액이 DB 완료 합계와 이 금액을 뺀 값이면 완료다. */
	private static Optional<Verdict> fromResponse(Claim claim, PgPayment pg) {
		if (pg.balanceAmount() != claim.paymentAmount() - (claim.refundedBefore() + claim.amount())) {
			return Optional.empty();
		}
		return newCancel(claim, pg).map(cancel -> new Verdict.Done(cancel.transactionKey(), cancel.canceledAt()));
	}

	/**
	 * 조회로 확인한다. PG 완료 합계와 잔액이 "DB 완료 합계 + 이 금액"과 맞으면 완료, "DB 완료 합계"(이 요청 전) 그대로면 미확정
	 * 유지, 그 밖의 불일치는 {@code BALANCE_MISMATCH}로 기록만 하고 미확정 유지다.
	 */
	private Verdict fromLookup(Claim claim, String reason) {
		LookupResult lookup = paymentGateway.findByPaymentKey(claim.paymentKey());
		if (!(lookup instanceof LookupResult.Found(PgPayment pg))) {
			return new Verdict.Pending(lookup instanceof LookupResult.Unknown(String code) ? code : reason);
		}
		int withThis = claim.refundedBefore() + claim.amount();
		if (pg.doneCancelAmount() == withThis && pg.balanceAmount() == claim.paymentAmount() - withThis) {
			Optional<PgPayment.PgCancel> cancel = newCancel(claim, pg);
			if (cancel.isPresent()) {
				return new Verdict.Done(cancel.get().transactionKey(), cancel.get().canceledAt());
			}
			return new Verdict.Pending(BALANCE_MISMATCH);
		}
		if (pg.doneCancelAmount() == claim.refundedBefore()
				&& pg.balanceAmount() == claim.paymentAmount() - claim.refundedBefore()) {
			return new Verdict.Pending(reason);
		}
		return new Verdict.Pending(BALANCE_MISMATCH);
	}

	private static Optional<PgPayment.PgCancel> newCancel(Claim claim, PgPayment pg) {
		return pg.cancels().stream()
				.filter(cancel -> cancel.isDone() && cancel.cancelAmount() == claim.amount()
						&& !claim.knownTransactions().contains(cancel.transactionKey()))
				.findFirst();
	}

	/** 그 환불 행과 결제 누계(정산 상태 포함)만 바꾸는 독립 트랜잭션. PENDING일 때만 반영한다. */
	private Outcome apply(Long recruitmentId, Long cancelId, Verdict verdict) {
		Recruitment recruitment = recruitmentRepository.findByIdForUpdate(recruitmentId).orElseThrow();
		PaymentCancel cancel = paymentCancelRepository.findById(cancelId).orElseThrow();
		if (!cancel.isPending()) {
			return new Outcome(cancel.getStatus(), List.of());
		}
		Payment payment = cancel.getPayment();
		Instant now = now();
		Optional<Settlement> settlement = settlementRepository.findByPaymentId(payment.getId());
		List<Long> followUps = new ArrayList<>();
		switch (verdict) {
			case Verdict.Done(String transactionKey, Instant canceledAt) -> {
				cancel.recordAttempt(null);
				cancel.markDone(transactionKey,
						canceledAt == null ? now : canceledAt.truncatedTo(ChronoUnit.MICROS));
				settlement.ifPresent(share -> share.onRefundStateChanged(now));
			}
			case Verdict.Failed(String code) -> {
				cancel.recordAttempt(code);
				cancel.markFailed(code);
				settlement.filter(share -> share.getStatus() != SettlementStatus.RELEASED)
						.ifPresent(share -> share.holdForRefundFailure(now));
				// 모집 취소 뒤 참여자 취소가 확정 실패하면 환불 가능 잔액이 다시 생긴다. 모집 취소 환불로 이어서 돌려준다.
				if (cancel.getReasonType() == PaymentCancelReason.PARTICIPANT_CANCELLED
						&& recruitment.getStatus() == RecruitmentStatus.CANCELLED) {
					reserveRecruitmentCancelRefund(payment).ifPresent(followUps::add);
				}
			}
			case Verdict.Pending(String code) -> cancel.recordAttempt(code);
		}
		return new Outcome(cancel.getStatus(), followUps);
	}

	/**
	 * 모집 취소에 따른 남은 잔액 환불을 예약한다. 잔액이 없거나 진행 중인 환불·같은 사유의 진행 중·완료 환불이 있으면 만들지 않는다.
	 * 모집 취소, 재동기화, 참여자 취소 실패 반영에서 같은 규칙을 쓴다. 호출자의 트랜잭션(모집글 행 잠금)에서 실행한다.
	 */
	Optional<Long> reserveRecruitmentCancelRefund(Payment payment) {
		if (payment.refundableAmount() < 1 || payment.hasPendingRefund()
				|| paymentCancelRepository.existsByPaymentIdAndReasonTypeAndStatusIn(payment.getId(),
						PaymentCancelReason.RECRUITMENT_CANCELLED, ACTIVE)) {
			return Optional.empty();
		}
		PaymentCancel refund = paymentCancelRepository
				.save(PaymentCancel.requestRemaining(payment, PaymentCancelReason.RECRUITMENT_CANCELLED));
		return Optional.of(refund.getId());
	}

	static String reasonText(PaymentCancelReason reason) {
		return switch (reason) {
			case RECRUITMENT_CANCELLED -> "MIRI 모집 취소 환불";
			case PURCHASE_ADJUSTMENT -> "MIRI 구매 확정 차액 환불";
			case PARTICIPANT_CANCELLED -> "MIRI 참여자 결제 취소";
		};
	}

	private Instant now() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

	private record Claim(PaymentCancelStatus current, boolean skipped, String paymentKey, int paymentAmount,
			int refundedBefore, int amount, UUID idempotencyKey, String reasonText, Set<String> knownTransactions) {

		static Claim settled(PaymentCancelStatus status) {
			return new Claim(status, false, "", 0, 0, 0, new UUID(0, 0), "", Set.of());
		}

		static Claim skip() {
			return new Claim(PaymentCancelStatus.PENDING, true, "", 0, 0, 0, new UUID(0, 0), "", Set.of());
		}

	}

	private sealed interface Verdict {

		record Done(String transactionKey, @org.jspecify.annotations.Nullable Instant canceledAt) implements Verdict {
		}

		record Failed(String code) implements Verdict {
		}

		record Pending(String code) implements Verdict {
		}

	}

	private record Outcome(PaymentCancelStatus status, List<Long> followUps) {
	}

}
