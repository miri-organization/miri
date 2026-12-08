package com.miri.backend.payment.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentPolicy;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentSyncResponse;
import com.miri.backend.payment.dto.PreparePaymentResponse;
import com.miri.backend.payment.gateway.ConfirmResult;
import com.miri.backend.payment.gateway.LookupResult;
import com.miri.backend.payment.gateway.PaymentGateway;
import com.miri.backend.payment.gateway.PgPayment;
import com.miri.backend.payment.repository.PaymentRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 결제 준비·승인·조회·재동기화(A1·A2·A4·A10, 결제 정책 3·7장).
 *
 * <p>트랜잭션 경계: 승인은 Tx1(모집글 행 잠금 → 검증 → READY를 CONFIRMING으로 선점 → 커밋) → PG 호출(트랜잭션 밖) →
 * Tx2(모집글 행 잠금 → CONFIRMING일 때만 결과 반영)이다. PG 호출 중에는 DB 트랜잭션과 행 잠금을 쥐지 않는다. 메서드에
 * {@code @Transactional}을 붙이지 않고 {@link TransactionTemplate}으로 경계를 명시한다.
 *
 * <p>외부 승인 성공과 로컬 저장 사이의 불일치는 생길 수 있다. Tx1이 먼저 커밋되므로 DB에는 결과 미확정(CONFIRMING) 시도로
 * 남고, 같은 멱등키 재요청이나 PG 조회로 복구한다. 결과 반영은 현재 상태 조건부라 두 경로가 같은 결과를 받아도 한 번만 반영된다.
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

	private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

	/** 토스 승인 기한(인증 후 10분, 설계서 2.2). 이 시간이 지난 미승인 결제는 다시 승인하지 않는다. */
	static final Duration CONFIRM_WINDOW = Duration.ofMinutes(10);

	/** 진행 중인 승인 요청과 겹치지 않도록 재동기화는 선점 후 이 시간이 지난 시도만 처리한다. */
	static final Duration SYNC_GRACE = Duration.ofSeconds(30);

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final PaymentRepository paymentRepository;

	private final PaymentGateway paymentGateway;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	/**
	 * 결제 준비(A1). 검증 순서: 잠금·존재(404) → 결제 필수(409) → 논리 상태 OPEN·CLOSED(409) → 참여(404) → 담당자 아님(409)
	 * → 유효 결제 없음(409) → 금액 100~1,000,000원(409). 금액은 서버가 주문 스냅샷으로 계산한다.
	 */
	public PreparePaymentResponse prepare(Long memberId, Long recruitmentId) {
		return transactionTemplate.execute(status -> {
			Recruitment recruitment = lock(recruitmentId);
			Instant now = now();
			if (!recruitment.isPaymentRequired()) {
				throw new BusinessException(ErrorCode.PAYMENT_NOT_REQUIRED);
			}
			requirePayable(recruitment, now);
			Participation participation = participationRepository.findWithItems(recruitmentId, memberId)
					.orElseThrow(() -> new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND));
			if (recruitment.isHostedBy(memberId)) {
				throw new BusinessException(ErrorCode.HOST_PAYMENT_NOT_ALLOWED);
			}
			requireNoActivePayment(recruitmentId, memberId);
			int amount = PaymentPolicy.requireAmount(participation.expectedAmount());
			Payment payment = paymentRepository.save(Payment.ready(recruitment, participation.getMember(),
					paymentGateway.provider(), amount, PaymentPolicy.orderFingerprint(participation.getItems())));
			return PreparePaymentResponse.of(payment, recruitment.getTitle());
		});
	}

	/**
	 * 결제 승인(A2). 결과가 확정되지 않으면 {@link ConfirmOutcome#pending()}이 true다(HTTP 202). PG가 확정 거절하면 시도를
	 * FAILED로 커밋한 뒤 409 {@code PAYMENT_REJECTED}를 던진다.
	 */
	public ConfirmOutcome confirm(Long memberId, Long recruitmentId, String orderId, String paymentKey, int amount) {
		Claim claim = transactionTemplate.execute(status -> claim(memberId, recruitmentId, orderId, paymentKey, amount));
		if (claim.done() != null) {
			return new ConfirmOutcome(claim.done(), false);
		}
		ConfirmResult result = confirmAtGateway(claim);
		Applied applied = transactionTemplate.execute(status -> apply(recruitmentId, claim.paymentId(), result));
		if (applied.rejected()) {
			throw new BusinessException(ErrorCode.PAYMENT_REJECTED);
		}
		return new ConfirmOutcome(view(recruitmentId, memberId), applied.status() == PaymentStatus.CONFIRMING);
	}

	/** 내 결제 상태(A4). 외부 호출을 하지 않는다. 담당자와 결제 필수가 아닌 모집은 결제 대상이 아니다. */
	public MyPaymentResponse getMine(Long memberId, Long recruitmentId) {
		return transactionTemplate.execute(status -> {
			Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
					.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
			List<Payment> attempts = paymentRepository.findByRecruitmentIdAndMemberIdOrderById(recruitmentId, memberId);
			if (attempts.isEmpty() && !participationRepository.existsByRecruitmentIdAndMemberId(recruitmentId,
					memberId)) {
				throw new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND);
			}
			if (!recruitment.isPaymentRequired() || recruitment.isHostedBy(memberId)) {
				return MyPaymentResponse.notRequired();
			}
			return MyPaymentResponse.of(attempts);
		});
	}

	/**
	 * 재동기화(A10, 승인 부분). 담당자는 모집 전체, 참여자는 본인의 승인 처리 중 시도를 PG 조회로 정리한다. 진행 중인 요청과 겹치지
	 * 않도록 선점 후 30초가 지난 시도만 처리한다. 화면 진입 시 한 번과 사용자의 명시적 요청으로만 호출한다(D18).
	 */
	public PaymentSyncResponse sync(Long memberId, Long recruitmentId) {
		List<Long> targets = transactionTemplate.execute(status -> syncTargets(memberId, recruitmentId));
		int paid = 0;
		int failed = 0;
		int confirming = 0;
		for (Long paymentId : targets) {
			PaymentStatus resolved = resolve(recruitmentId, paymentId);
			switch (resolved) {
				case PAID -> paid++;
				case FAILED -> failed++;
				default -> confirming++;
			}
		}
		return new PaymentSyncResponse(paid, failed, confirming);
	}

	// ── 승인 ──

	private Claim claim(Long memberId, Long recruitmentId, String orderId, String paymentKey, int amount) {
		Recruitment recruitment = lock(recruitmentId);
		Instant now = now();
		Payment payment = paymentRepository.findByRecruitmentIdAndMemberIdAndOrderId(recruitmentId, memberId, orderId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_FOUND));
		// 클라이언트 금액은 비교에만 쓴다. 다르면 PG를 호출하지 않는다.
		if (amount != payment.getAmount()) {
			throw new BusinessException(ErrorCode.PAYMENT_AMOUNT_MISMATCH);
		}
		switch (payment.getStatus()) {
			case PAID -> {
				return Claim.done(MyPaymentResponse.of(attempts(recruitmentId, memberId)));
			}
			case FAILED -> throw new BusinessException(ErrorCode.PAYMENT_FAILED);
			case CONFIRMING -> {
				// 결과 미확정 시도의 재요청. 상태를 바꾸지 않고 저장된 키와 멱등키로 다시 승인한다.
				if (!paymentKey.equals(payment.getPaymentKey())) {
					throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
				}
				return Claim.of(payment);
			}
			case READY -> {
				if (payment.isReadyExpiredAt(now)) {
					throw new BusinessException(ErrorCode.PAYMENT_EXPIRED);
				}
				requirePayable(recruitment, now);
				Participation participation = participationRepository.findWithItems(recruitmentId, memberId)
						.orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_ORDER_CHANGED));
				if (!payment.matchesOrder(PaymentPolicy.orderFingerprint(participation.getItems()))) {
					throw new BusinessException(ErrorCode.PAYMENT_ORDER_CHANGED);
				}
				requireNoActivePayment(recruitmentId, memberId);
				payment.startConfirming(paymentKey, now);
				// V9 uk_payment_active가 최종 방어선이다. 위반은 커밋 전에 드러나 409로 바뀐다.
				paymentRepository.flush();
				return Claim.of(payment);
			}
		}
		throw new IllegalStateException("unknown payment status " + payment.getStatus());
	}

	private ConfirmResult confirmAtGateway(Claim claim) {
		requireNoTransaction();
		ConfirmResult result = paymentGateway.confirm(claim.paymentKey(), claim.orderId(), claim.amount(),
				claim.idempotencyKey());
		if (result instanceof ConfirmResult.AlreadyProcessed) {
			// 다른 요청으로 이미 처리됨. 조회로 실제 상태를 확정한다.
			LookupResult lookup = paymentGateway.findByOrderId(claim.orderId());
			if (lookup instanceof LookupResult.Found(PgPayment payment) && payment.isDone()) {
				return new ConfirmResult.Approved(payment);
			}
			return new ConfirmResult.Unknown("ALREADY_PROCESSED_UNRESOLVED");
		}
		return result;
	}

	/** Tx2. CONFIRMING일 때만 결과를 반영한다. 이미 반영됐으면 현재 상태를 돌려준다. */
	private Applied apply(Long recruitmentId, Long paymentId, ConfirmResult result) {
		lock(recruitmentId);
		Payment payment = paymentRepository.findById(paymentId).orElseThrow();
		if (payment.getStatus() != PaymentStatus.CONFIRMING) {
			return new Applied(payment.getStatus(), false);
		}
		Instant now = now();
		switch (result) {
			case ConfirmResult.Approved(PgPayment pg) -> {
				if (pg.totalAmount() != payment.getAmount() || !pg.orderId().equals(payment.getOrderId())) {
					// PG가 다른 금액·주문으로 승인했다고 답하면 결제 완료로 단정하지 않는다. 운영 확인이 필요하다.
					log.error("PG approval does not match stored payment id={} orderId={}", paymentId,
							payment.getOrderId());
					return new Applied(PaymentStatus.CONFIRMING, false);
				}
				Instant approvedAt = pg.approvedAt() == null ? now : pg.approvedAt().truncatedTo(ChronoUnit.MICROS);
				payment.markPaid(pg.totalAmount(), approvedAt, pg.method(), pg.partialCancelable());
				return new Applied(PaymentStatus.PAID, false);
			}
			case ConfirmResult.Rejected(String code) -> {
				payment.markFailed(code, now);
				return new Applied(PaymentStatus.FAILED, true);
			}
			case ConfirmResult.AlreadyProcessed() -> {
				return new Applied(PaymentStatus.CONFIRMING, false);
			}
			case ConfirmResult.Unknown(String reason) -> {
				log.info("Payment confirmation unresolved id={} reason={}", paymentId, reason);
				return new Applied(PaymentStatus.CONFIRMING, false);
			}
		}
	}

	// ── 재동기화 ──

	private List<Long> syncTargets(Long memberId, Long recruitmentId) {
		Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		List<Payment> confirming;
		if (recruitment.isHostedBy(memberId)) {
			confirming = paymentRepository.findByRecruitmentIdAndStatusOrderById(recruitmentId, PaymentStatus.CONFIRMING);
		}
		else {
			if (paymentRepository.findByRecruitmentIdAndMemberIdOrderById(recruitmentId, memberId).isEmpty()
					&& !participationRepository.existsByRecruitmentIdAndMemberId(recruitmentId, memberId)) {
				throw new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND);
			}
			confirming = paymentRepository.findByRecruitmentIdAndMemberIdAndStatusOrderById(recruitmentId, memberId,
					PaymentStatus.CONFIRMING);
		}
		Instant now = now();
		return confirming.stream()
				.filter(payment -> !now.isBefore(payment.getConfirmStartedAt().plus(SYNC_GRACE)))
				.map(Payment::getId).toList();
	}

	/**
	 * 승인 처리 중 시도 하나를 PG 조회로 확정한다. 인증만 된 결제는 승인 기한 안이면 같은 멱등키로 다시 승인한다.
	 * 조회가 실패하면 미확정으로 둔다.
	 */
	private PaymentStatus resolve(Long recruitmentId, Long paymentId) {
		Claim claim = transactionTemplate.execute(status -> {
			Payment payment = paymentRepository.findById(paymentId).orElseThrow();
			return payment.getStatus() == PaymentStatus.CONFIRMING ? Claim.of(payment) : null;
		});
		if (claim == null) {
			return PaymentStatus.CONFIRMING;
		}
		requireNoTransaction();
		boolean withinWindow = now().isBefore(claim.confirmStartedAt().plus(CONFIRM_WINDOW));
		LookupResult lookup = paymentGateway.findByOrderId(claim.orderId());
		ConfirmResult result = switch (lookup) {
			case LookupResult.Found(PgPayment pg) when pg.isDone() -> new ConfirmResult.Approved(pg);
			case LookupResult.Found(PgPayment pg) when PgPayment.IN_PROGRESS.equals(pg.status()) -> withinWindow
					? confirmAtGateway(claim) : new ConfirmResult.Rejected("CONFIRM_WINDOW_EXPIRED");
			case LookupResult.Found(PgPayment pg) when "ABORTED".equals(pg.status()) || "EXPIRED".equals(pg.status()) ->
				new ConfirmResult.Rejected(pg.status());
			// 취소 등 그 밖의 상태는 결제 완료나 실패로 단정하지 않는다.
			case LookupResult.Found found -> new ConfirmResult.Unknown("PG_STATUS_" + found.payment().status());
			case LookupResult.NotFound notFound -> withinWindow ? confirmAtGateway(claim)
					: new ConfirmResult.Rejected("NOT_FOUND_PAYMENT");
			case LookupResult.Unknown unknown -> new ConfirmResult.Unknown(unknown.reason());
		};
		return transactionTemplate.execute(status -> apply(recruitmentId, paymentId, result)).status();
	}

	// ── 공통 ──

	private void requirePayable(Recruitment recruitment, Instant now) {
		RecruitmentStatus status = recruitment.statusAt(now);
		if (status != RecruitmentStatus.OPEN && status != RecruitmentStatus.CLOSED) {
			throw new BusinessException(ErrorCode.PAYMENT_NOT_OPEN);
		}
	}

	private void requireNoActivePayment(Long recruitmentId, Long memberId) {
		for (Payment payment : paymentRepository.findByRecruitmentIdAndMemberIdOrderById(recruitmentId, memberId)) {
			if (payment.getStatus() == PaymentStatus.CONFIRMING) {
				throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
			}
			if (payment.isActive()) {
				throw new BusinessException(ErrorCode.PAYMENT_ALREADY_COMPLETED);
			}
		}
	}

	private MyPaymentResponse view(Long recruitmentId, Long memberId) {
		return transactionTemplate.execute(status -> MyPaymentResponse.of(attempts(recruitmentId, memberId)));
	}

	private List<Payment> attempts(Long recruitmentId, Long memberId) {
		return paymentRepository.findByRecruitmentIdAndMemberIdOrderById(recruitmentId, memberId);
	}

	private Recruitment lock(Long recruitmentId) {
		return recruitmentRepository.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
	}

	/** PG 호출은 DB 트랜잭션 밖에서만 한다(결제 정책 7장). 어기면 프로그래밍 오류다. */
	private static void requireNoTransaction() {
		Assert.state(!TransactionSynchronizationManager.isActualTransactionActive(),
				"payment gateway must not be called inside a database transaction");
	}

	/** DATETIME(6)에 맞춰 마이크로초로 자른다. 모집·구매 서비스와 같은 정밀도다. */
	private Instant now() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

	/** 승인 결과. {@code pending}이면 결과 미확정(HTTP 202)이다. */
	public record ConfirmOutcome(MyPaymentResponse payment, boolean pending) {
	}

	/** Tx1의 결과. 이미 결제 완료면 {@code done}만 있다. */
	private record Claim(@Nullable MyPaymentResponse done, Long paymentId, String orderId, String paymentKey,
			int amount, UUID idempotencyKey, Instant confirmStartedAt) {

		static Claim done(MyPaymentResponse done) {
			return new Claim(done, 0L, "", "", 0, new UUID(0, 0), Instant.EPOCH);
		}

		static Claim of(Payment payment) {
			return new Claim(null, payment.getId(), payment.getOrderId(), payment.getPaymentKey(), payment.getAmount(),
					payment.getConfirmIdempotencyKey(), payment.getConfirmStartedAt());
		}

	}

	private record Applied(PaymentStatus status, boolean rejected) {
	}

}
