package com.miri.backend.payment.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.Assert;

import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PaymentPolicy;
import com.miri.backend.payment.domain.PaymentCancel;
import com.miri.backend.payment.domain.PaymentCancelReason;
import com.miri.backend.payment.domain.PaymentCancelStatus;
import com.miri.backend.payment.domain.PaymentStatus;
import com.miri.backend.payment.domain.PurchaseTargets;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.domain.SettlementStatus;
import com.miri.backend.payment.dto.MyPaymentResponse;
import com.miri.backend.payment.dto.PaymentStatusResponse;
import com.miri.backend.payment.dto.PaymentSyncResponse;
import com.miri.backend.payment.dto.PreparePaymentResponse;
import com.miri.backend.payment.gateway.ConfirmResult;
import com.miri.backend.payment.gateway.LookupResult;
import com.miri.backend.payment.gateway.PaymentGateway;
import com.miri.backend.payment.gateway.PgPayment;
import com.miri.backend.payment.repository.PaymentCancelRepository;
import com.miri.backend.payment.repository.PaymentRepository;
import com.miri.backend.payment.repository.SettlementRepository;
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
 *
 * <p>결과 확정의 근거는 PG의 답뿐이다. 시도 하나에는 멱등키가 하나뿐이고 A2 재요청과 A10 재승인이 모두 그 키를 쓰므로, PG는 두
 * 경로에 같은 결과(또는 "같은 키 요청 처리 중")를 돌려준다. 그래서 서로 모순되는 결과를 확정할 수 없다. 서버 시각으로 승인 기한
 * 경과를 추정해 실패를 확정하지 않는다(Codex 9-2 결함 1).
 *
 * <p>결제 시도는 만들 때 저장한 공급자로만 처리한다. 현재 설정된 공급자와 다르면 PG를 부르지 않고 503
 * {@code PAYMENT_PROVIDER_UNAVAILABLE}로 제한하며 상태를 바꾸지 않는다(Codex 9-2 결함 2).
 */
@Service
@RequiredArgsConstructor
public class PaymentService {

	private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

	/** 막 시작한 승인 요청과 PG 호출이 겹치지 않도록 재동기화는 선점 후 이 시간이 지난 시도만 처리한다. 정합성은 멱등키가 보장한다. */
	static final Duration SYNC_GRACE = Duration.ofSeconds(30);

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final PaymentRepository paymentRepository;

	private final PaymentCancelRepository paymentCancelRepository;

	private final SettlementRepository settlementRepository;

	private final RefundService refundService;

	private final ContributionPointService contributionPointService;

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
		// 반영과 응답 본문을 같은 트랜잭션(모집글 행 잠금 아래)에서 만든다. HTTP 상태와 본문이 같은 스냅샷을 쓴다.
		Settled settled = transactionTemplate.execute(status -> {
			Applied applied = apply(recruitmentId, claim.paymentId(), result);
			return new Settled(applied, view(recruitmentId, memberId));
		});
		// 응답은 이 요청의 PG 결과가 아니라 반영 후 저장된 상태를 따른다. 다른 경로가 먼저 확정했어도 응답과 DB가 같다.
		if (settled.applied().status() == PaymentStatus.FAILED) {
			throw new BusinessException(
					settled.applied().rejected() ? ErrorCode.PAYMENT_REJECTED : ErrorCode.PAYMENT_FAILED);
		}
		return new ConfirmOutcome(settled.view(), settled.applied().status() == PaymentStatus.CONFIRMING);
	}

	/** 내 결제 상태(A4). 외부 호출을 하지 않는다. 담당자와 결제 필수가 아닌 모집은 결제 대상이 아니다. */
	public MyPaymentResponse getMine(Long memberId, Long recruitmentId) {
		return transactionTemplate.execute(status -> {
			Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
					.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
			// 철회한 참여자는 시도 이력이 남아 있어도 미참여다(주문 정책 P8과 같다). 철회는 유효 결제가 없을 때만 가능하다.
			requireParticipation(recruitmentId, memberId);
			if (!recruitment.isPaymentRequired() || recruitment.isHostedBy(memberId)) {
				return MyPaymentResponse.notRequired();
			}
			return view(recruitmentId, memberId);
		});
	}

	/**
	 * 참여자 결제 취소(A5, 설계서 7.1). 구매 시작 전(OPEN·CLOSED)에만, 결제 완료 후 남은 잔액 전체를 환불한다(부분 금액 불가).
	 * 진행 중·결과 미확정 취소가 있으면 새 환불을 만들지 않고 같은 행의 고정 멱등키로 다시 요청한다. 확정 실패 뒤에는 새 환불
	 * 행(새 멱등키)을 만든다. 예약을 커밋한 뒤 트랜잭션 밖에서 PG를 호출하고, 응답은 A4다(취소 처리 중·실패·완료가 상태로 보인다).
	 *
	 * <p>검증 순서: 잠금·존재(404) → 결제 필수(409) → 참여(404) → 담당자 아님·논리 상태 OPEN·CLOSED(409)
	 * → 승인 처리 중 아님(409) → 취소할 결제(409) → 공급자 일치(503).
	 */
	public MyPaymentResponse cancelMine(Long memberId, Long recruitmentId) {
		List<Long> refunds = transactionTemplate.execute(status -> {
			Recruitment recruitment = lock(recruitmentId);
			Instant now = now();
			if (!recruitment.isPaymentRequired()) {
				throw new BusinessException(ErrorCode.PAYMENT_NOT_REQUIRED);
			}
			requireParticipation(recruitmentId, memberId);
			RecruitmentStatus state = recruitment.statusAt(now);
			if (recruitment.isHostedBy(memberId)
					|| (state != RecruitmentStatus.OPEN && state != RecruitmentStatus.CLOSED)) {
				throw new BusinessException(ErrorCode.PAYMENT_NOT_CANCELLABLE);
			}
			List<Payment> attempts = attempts(recruitmentId, memberId);
			if (attempts.stream().anyMatch(payment -> payment.getStatus() == PaymentStatus.CONFIRMING)) {
				throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
			}
			Payment payment = attempts.stream()
					.filter(attempt -> attempt.getStatus() == PaymentStatus.PAID && attempt.isActive())
					.reduce((first, second) -> second)
					.orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_NOT_CANCELLABLE));
			requireSameProvider(payment);
			List<Long> pending = paymentCancelRepository.findByPaymentIdOrderById(payment.getId()).stream()
					.filter(PaymentCancel::isPending).map(PaymentCancel::getId).toList();
			if (!pending.isEmpty()) {
				return pending;
			}
			return List.of(paymentCancelRepository
					.save(PaymentCancel.requestRemaining(payment, PaymentCancelReason.PARTICIPANT_CANCELLED)).getId());
		});
		refundService.execute(recruitmentId, refunds);
		return transactionTemplate.execute(status -> view(recruitmentId, memberId));
	}

	/**
	 * 수령 확인(A7). 본인 정산 몫의 수령 시각을 처음 한 번 기록한다. 담당자의 모집 완료(픽업 완료)와 별개인 참여자 본인의 확인이다.
	 * 필요한 환불(결제 − 정산)이 완료돼 있으면 모의 정산 완료, 아니면 대기로 남고 환불 완료가 반영될 때 완료된다. 환불 실패
	 * 보류에서도 수령 사실은 기록하며 보류는 유지한다. 이미 확인했으면 409 {@code PICKUP_ALREADY_CONFIRMED}로 아무것도 바꾸지 않는다.
	 *
	 * <p>검증 순서: 잠금·존재(404) → 논리 상태 PURCHASE_CONFIRMED·COMPLETED(409) → 본인 정산 몫(404) → 최초 확인(409)
	 * → 정산 상태(409). 환불 반영과 같은 모집글 행 잠금으로 직렬화되므로 "수령 확인 AND 환불 완료"는 나중에 온 쪽이 완료시킨다.
	 *
	 * <p>최초 수령 저장과 같은 트랜잭션에서 기여 포인트 예약을 확정하고 담당자에게 1P를 적립한다(Task 10-1). 예약이 만료·반환됐거나
	 * 없으면 포인트만 바뀌지 않는다. 포인트 기록이 실패하면 수령 확인도 롤백된다. 적립받을 담당자 계정이 아직 없으면 이
	 * 트랜잭션을 롤백하고 계정을 만든 뒤 다시 실행한다.
	 */
	public MyPaymentResponse confirmPickup(Long memberId, Long recruitmentId) {
		return contributionPointService.executeWithAccounts(status -> {
			Settlement settlement = lockOwnSettlement(memberId, recruitmentId);
			settlement.confirmReceipt(now());
			// 최초 수령 저장 지점. 중복 확인은 위에서 409로 끝나므로 확정·적립은 한 번만 일어난다.
			contributionPointService.captureOnReceipt(settlement.getRecruitment(), memberId);
			return view(recruitmentId, memberId);
		});
	}

	/**
	 * 미수령 신고(A8). 수령 확인 전의 정산 대기에서만, 그 몫만 보류한다(D9). 자동 환불·분쟁 처리는 하지 않는다. 신고 뒤에도 참여자가
	 * 수령을 확인하면 보류가 풀린다. 검증 순서: 사유 규칙(400) → 잠금·존재(404) → 논리 상태(409) → 본인 정산 몫(404)
	 * → 대기·수령 확인 전(409).
	 */
	public MyPaymentResponse reportPickupIssue(Long memberId, Long recruitmentId, @Nullable String reason) {
		String issue = Settlement.issueReason(reason);
		return transactionTemplate.execute(status -> {
			Settlement settlement = lockOwnSettlement(memberId, recruitmentId);
			settlement.reportNonReceipt(issue, now());
			return view(recruitmentId, memberId);
		});
	}

	/**
	 * 담당자 결제 현황(A6). 외부 호출을 하지 않는다. 담당자만 볼 수 있고(403), 결제 필수 모집이어야 한다(409).
	 */
	public PaymentStatusResponse getStatus(Long memberId, Long recruitmentId) {
		return transactionTemplate.execute(status -> {
			Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
					.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
			if (!recruitment.isHostedBy(memberId)) {
				throw new BusinessException(ErrorCode.ACCESS_DENIED);
			}
			if (!recruitment.isPaymentRequired()) {
				throw new BusinessException(ErrorCode.PAYMENT_NOT_REQUIRED);
			}
			List<Payment> payments = paymentRepository.findByRecruitmentIdOrderById(recruitmentId);
			List<PaymentCancel> cancels = paymentCancelRepository.findByPaymentRecruitmentIdOrderById(recruitmentId);
			Map<Long, Settlement> settlements = settlementRepository.findByPaymentRecruitmentIdOrderById(recruitmentId)
					.stream().collect(Collectors.toMap(share -> share.getPayment().getId(), share -> share));
			Set<Long> targets = PurchaseTargets.memberIds(memberId, payments, cancels);
			List<PaymentStatusResponse.Row> included = new ArrayList<>();
			List<PaymentStatusResponse.Row> excluded = new ArrayList<>();
			for (Participation participation : participationRepository.findAllWithMemberAndItems(recruitmentId)) {
				Long participant = participation.getMember().getId();
				PaymentStatusResponse.Row row = row(participation, participant.equals(memberId),
						payments.stream().filter(payment -> payment.getMember().getId().equals(participant)).toList(),
						cancels, settlements);
				(targets.contains(participant) ? included : excluded).add(row);
			}
			List<Payment> paid = payments.stream().filter(payment -> payment.getStatus() == PaymentStatus.PAID).toList();
			return new PaymentStatusResponse(true, included, excluded,
					paid.stream().mapToInt(Payment::getAmount).sum(),
					paid.stream().mapToInt(Payment::getRefundedAmount).sum(),
					paid.stream().mapToInt(payment -> payment.getRefundReservedAmount() - payment.getRefundedAmount())
							.sum(),
					settlementTotal(settlements, SettlementStatus.WAITING),
					settlementTotal(settlements, SettlementStatus.ON_HOLD),
					settlementTotal(settlements, SettlementStatus.RELEASED),
					(int) payments.stream().filter(payment -> payment.getStatus() == PaymentStatus.CONFIRMING).count(),
					(int) settlements.values().stream().filter(share -> share.getReceivedAt() == null).count());
		});
	}

	/**
	 * 재동기화(A10). 담당자는 모집 전체, 참여자는 본인의 결과 미확정 승인과 진행 중·결과 미확정 환불을 PG로 정리한다.
	 * 승인은 막 시작한 요청과의 불필요한 중복 호출을 줄이려고 선점 후 30초가 지난 시도만 처리한다(정합성은 같은 멱등키가 보장한다).
	 * 환불은 저장된 멱등키로 다시 요청하고 완료 여부를 잔액·취소 이력으로 판정한다. 모집이 취소됐으면 다시 생긴 환불 가능 잔액을
	 * 모집 취소 환불로 요청한다. 화면 진입 시 한 번과 사용자의 명시적 요청으로만 호출한다(D18). 처리할 대상 중 저장된 공급자가
	 * 현재와 다른 것이 있으면 아무것도 호출하지 않고 503이다.
	 */
	public PaymentSyncResponse sync(Long memberId, Long recruitmentId) {
		SyncPlan plan = transactionTemplate.execute(status -> syncPlan(memberId, recruitmentId));
		int paid = 0;
		int failed = 0;
		int confirming = 0;
		for (Long paymentId : plan.approvals()) {
			PaymentStatus resolved = resolve(recruitmentId, paymentId);
			switch (resolved) {
				case PAID -> paid++;
				case FAILED -> failed++;
				default -> confirming++;
			}
		}
		Map<Long, PaymentCancelStatus> refunds = refundService.execute(recruitmentId, plan.refunds());
		return new PaymentSyncResponse(paid, failed, confirming, count(refunds, PaymentCancelStatus.DONE),
				count(refunds, PaymentCancelStatus.FAILED), count(refunds, PaymentCancelStatus.PENDING));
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
				return Claim.done(view(recruitmentId, memberId));
			}
			case FAILED -> throw new BusinessException(ErrorCode.PAYMENT_FAILED);
			case CONFIRMING -> {
				// 결과 미확정 시도의 재요청. 상태를 바꾸지 않고 저장된 키와 멱등키로 다시 승인한다.
				if (!paymentKey.equals(payment.getPaymentKey())) {
					throw new BusinessException(ErrorCode.PAYMENT_IN_PROGRESS);
				}
				requireSameProvider(payment);
				return Claim.of(payment);
			}
			case READY -> {
				if (payment.isReadyExpiredAt(now)) {
					throw new BusinessException(ErrorCode.PAYMENT_EXPIRED);
				}
				requireSameProvider(payment);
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
			if (payment.getStatus() == PaymentStatus.FAILED && result instanceof ConfirmResult.Approved) {
				// 같은 멱등키만 쓰므로 생기지 않아야 한다. 생기면 PG 승인 결제를 운영에서 확인해야 한다.
				log.error("PG approved a payment already stored as FAILED id={} orderId={}", paymentId,
						payment.getOrderId());
			}
			return new Applied(payment.getStatus(), false);
		}
		// 다른 공급자의 응답으로 결과를 확정하지 않는다. 선점 단계에서 이미 막지만 반영 지점에서도 지킨다.
		requireSameProvider(payment);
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

	/** 재동기화 대상 선정. 모집 취소 뒤 다시 생긴 잔액의 환불 예약이 있을 수 있어 모집글 행을 잠근다. */
	private SyncPlan syncPlan(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lock(recruitmentId);
		boolean host = recruitment.isHostedBy(memberId);
		if (!host) {
			requireParticipation(recruitmentId, memberId);
		}
		List<Payment> payments = host ? paymentRepository.findByRecruitmentIdOrderById(recruitmentId)
				: attempts(recruitmentId, memberId);
		Instant now = now();
		List<Payment> approvals = payments.stream()
				.filter(payment -> payment.getStatus() == PaymentStatus.CONFIRMING
						&& !now.isBefore(payment.getConfirmStartedAt().plus(SYNC_GRACE)))
				.toList();
		List<PaymentCancel> pending = (host ? paymentCancelRepository.findByPaymentRecruitmentIdOrderById(recruitmentId)
				: paymentCancelRepository.findByPaymentRecruitmentIdAndPaymentMemberIdOrderById(recruitmentId, memberId))
				.stream().filter(PaymentCancel::isPending).toList();
		boolean cancelled = recruitment.getStatus() == RecruitmentStatus.CANCELLED;
		List<Payment> regained = cancelled ? payments.stream()
				.filter(payment -> payment.getStatus() == PaymentStatus.PAID && payment.refundableAmount() > 0
						&& !payment.hasPendingRefund())
				.toList() : List.of();
		// 공급자 일치는 아무것도 바꾸거나 호출하기 전에 대상 전체에 대해 확인한다.
		approvals.forEach(this::requireSameProvider);
		pending.forEach(cancel -> requireSameProvider(cancel.getPayment()));
		regained.forEach(this::requireSameProvider);
		List<Long> refunds = new ArrayList<>(pending.stream().map(PaymentCancel::getId).toList());
		regained.forEach(payment -> refundService.reserveRecruitmentCancelRefund(payment).ifPresent(refunds::add));
		return new SyncPlan(approvals.stream().map(Payment::getId).toList(), refunds);
	}

	/**
	 * 승인 처리 중 시도 하나를 PG 조회로 확정한다. PG에 승인된 결제가 없으면(인증만 된 IN_PROGRESS 또는 404) 저장된 멱등키로
	 * 다시 승인을 요청해 PG의 답을 받는다. 기한이 지났으면 PG가 확정 거절하고, 같은 키의 다른 요청이 처리 중이면 미확정을 돌려준다.
	 * 조회가 실패하거나 판단할 수 없는 상태면 미확정으로 둔다.
	 */
	private PaymentStatus resolve(Long recruitmentId, Long paymentId) {
		Payment snapshot = transactionTemplate.execute(status -> paymentRepository.findById(paymentId).orElseThrow());
		if (snapshot.getStatus() != PaymentStatus.CONFIRMING) {
			// 대상 선정 뒤 다른 요청이 이미 확정했다. 확인 중이 아니라 실제 상태로 집계한다.
			return snapshot.getStatus();
		}
		Claim claim = Claim.of(snapshot);
		requireNoTransaction();
		LookupResult lookup = paymentGateway.findByOrderId(claim.orderId());
		ConfirmResult result = switch (lookup) {
			case LookupResult.Found(PgPayment pg) when pg.isDone() -> new ConfirmResult.Approved(pg);
			case LookupResult.Found(PgPayment pg) when PgPayment.IN_PROGRESS.equals(pg.status()) -> confirmAtGateway(claim);
			case LookupResult.Found(PgPayment pg) when "ABORTED".equals(pg.status()) || "EXPIRED".equals(pg.status()) ->
				new ConfirmResult.Rejected(pg.status());
			// 취소 등 그 밖의 상태는 결제 완료나 실패로 단정하지 않는다.
			case LookupResult.Found found -> new ConfirmResult.Unknown("PG_STATUS_" + found.payment().status());
			case LookupResult.NotFound notFound -> confirmAtGateway(claim);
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

	/** 시도를 만든 공급자와 현재 공급자가 같아야 PG를 부르거나 PG 응답을 반영한다. 다르면 상태를 바꾸지 않고 503이다. */
	private void requireSameProvider(Payment payment) {
		if (payment.getProvider() != paymentGateway.provider()) {
			log.warn("Payment provider mismatch id={} stored={} configured={}", payment.getId(), payment.getProvider(),
					paymentGateway.provider());
			throw new BusinessException(ErrorCode.PAYMENT_PROVIDER_UNAVAILABLE);
		}
	}

	private void requireParticipation(Long recruitmentId, Long memberId) {
		if (!participationRepository.existsByRecruitmentIdAndMemberId(recruitmentId, memberId)) {
			throw new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND);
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

	/** 모집글 행을 잠그고 수령 확인·미수령 신고가 가능한 단계의 본인 정산 몫을 찾는다. 담당자와 비결제 참여자는 몫이 없다(404). */
	private Settlement lockOwnSettlement(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lock(recruitmentId);
		RecruitmentStatus state = recruitment.statusAt(now());
		if (state != RecruitmentStatus.PURCHASE_CONFIRMED && state != RecruitmentStatus.COMPLETED) {
			throw new BusinessException(ErrorCode.SETTLEMENT_NOT_ACTIONABLE);
		}
		return settlementRepository.findByPaymentRecruitmentIdAndPaymentMemberId(recruitmentId, memberId)
				.orElseThrow(() -> new BusinessException(ErrorCode.SETTLEMENT_NOT_FOUND));
	}

	/** A4 응답. 시도, 그 시도들의 환불, 보이는 결제의 정산 몫을 같은 트랜잭션에서 읽는다. */
	private MyPaymentResponse view(Long recruitmentId, Long memberId) {
		return MyPaymentResponse.of(attempts(recruitmentId, memberId),
				paymentCancelRepository.findByPaymentRecruitmentIdAndPaymentMemberIdOrderById(recruitmentId, memberId),
				payment -> settlementRepository.findByPaymentId(payment.getId()).orElse(null));
	}

	private static PaymentStatusResponse.Row row(Participation participation, boolean host, List<Payment> attempts,
			List<PaymentCancel> cancels, Map<Long, Settlement> settlements) {
		String nickname = participation.getMember().getNickname();
		if (host) {
			return new PaymentStatusResponse.Row(participation.getId(), nickname, true,
					MyPaymentResponse.State.NOT_REQUIRED, null, 0, 0, false, null, null, null, null, null);
		}
		MyPaymentResponse view = MyPaymentResponse.of(attempts, cancels, payment -> settlements.get(payment.getId()));
		Payment shown = MyPaymentResponse.shown(attempts);
		MyPaymentResponse.SettlementView settlement = view.settlement();
		return new PaymentStatusResponse.Row(participation.getId(), nickname, false, view.state(), view.amount(),
				view.refundedAmount(), view.refundPendingAmount(), view.refundFailed(),
				shown == null ? null : shown.getPartialCancelable(),
				settlement == null ? null : settlement.status(), settlement == null ? null : settlement.amount(),
				settlement == null ? null : settlement.holdReason(), settlement == null ? null : settlement.receivedAt());
	}

	private static int settlementTotal(Map<Long, Settlement> settlements, SettlementStatus status) {
		return settlements.values().stream().filter(share -> share.getStatus() == status)
				.mapToInt(Settlement::getAmount).sum();
	}

	private static int count(Map<Long, PaymentCancelStatus> results, PaymentCancelStatus status) {
		return (int) results.values().stream().filter(status::equals).count();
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
			int amount, UUID idempotencyKey) {

		static Claim done(MyPaymentResponse done) {
			return new Claim(done, 0L, "", "", 0, new UUID(0, 0));
		}

		static Claim of(Payment payment) {
			return new Claim(null, payment.getId(), payment.getOrderId(), payment.getPaymentKey(), payment.getAmount(),
					payment.getConfirmIdempotencyKey());
		}

	}

	private record Applied(PaymentStatus status, boolean rejected) {
	}

	private record Settled(Applied applied, MyPaymentResponse view) {
	}

	private record SyncPlan(List<Long> approvals, List<Long> refunds) {
	}

}
