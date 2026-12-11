package com.miri.backend.purchase.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.payment.domain.PurchasePayments;
import com.miri.backend.payment.service.PaymentGuard;
import com.miri.backend.payment.service.PurchasePaymentService;
import com.miri.backend.payment.service.RefundService;
import com.miri.backend.purchase.domain.AmountLine;
import com.miri.backend.purchase.domain.ConfirmBlocker;
import com.miri.backend.purchase.domain.PurchaseConditions;
import com.miri.backend.purchase.domain.PurchaseLine;
import com.miri.backend.purchase.domain.PurchaseRequestPolicy;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.dto.PurchaseConfirmRequest;
import com.miri.backend.purchase.dto.PurchaseItemsRequest;
import com.miri.backend.purchase.dto.PurchaseSheetResponse;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.service.ReceiptAnalysisEdits;
import com.miri.backend.receipt.service.ReceiptAnalysisInvalidator;
import com.miri.backend.recruitment.domain.AnalysisUsage;
import com.miri.backend.recruitment.domain.ConfirmPath;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.dto.RecruitmentResponse;
import com.miri.backend.recruitment.dto.RecruitmentResponse.ViewerRole;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 구매 진행(구매 정책 3~7장). 쓰기는 트랜잭션의 첫 DB 작업으로 모집글 행을 잠그고, 그 뒤에 현재 시각을 읽어 논리 상태를 검사한다.
 * 참여와 품목은 잠금 뒤에 읽으므로 앞서 잠금을 가졌던 요청의 결과를 본다. 구매 단계에서는 주문이 바뀌지 않아 따로 잠그지 않는다.
 *
 * <p>결제 필수 모집(Task 9-3)은 결제를 마친 참여자만 구매 대상이다(D4). 미결제 참여자는 구매 시작 때 "결제 미완료"로 기록되고 구매
 * 목록·수량·확정 조건에서 빠진다(D17). 구매 확정은 차액 환불과 정산을 함께 예약하고, 커밋한 뒤 트랜잭션 밖에서 환불을 실행한다.
 */
@Service
@RequiredArgsConstructor
public class PurchaseService {

	/** 권한표 9.3장의 "실제 구매 결과 조회"가 허용되는 상태. */
	private static final Set<RecruitmentStatus> SHEET_VISIBLE = EnumSet.of(RecruitmentStatus.PURCHASING,
			RecruitmentStatus.PURCHASE_CONFIRMED, RecruitmentStatus.COMPLETED);

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final PaymentGuard paymentGuard;

	private final PurchasePaymentService purchasePaymentService;

	private final RefundService refundService;

	private final ContributionPointService contributionPointService;

	private final ReceiptAnalysisInvalidator receiptAnalysisInvalidator;

	private final ReceiptAnalysisEdits receiptAnalysisEdits;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	/**
	 * 검증 순서: 잠금·존재(404) → 담당자(403) → 논리 상태 CLOSED(409) → (결제 필수) 승인 처리 중·참여자 취소 미확정(409)
	 * → (결제 필수) 결제 완료 비담당 참여자(409 {@code NO_PAID_PARTICIPANTS}, 담당자만 있어도 같다) → 담당자 외 참여자(409).
	 */
	@Transactional
	public RecruitmentResponse start(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		boolean closed = recruitment.statusAt(now) == RecruitmentStatus.CLOSED;
		// 결제 필수 모집은 승인 처리 중·참여자 취소 미확정이면 일시 제한한다(D19). 상태 오류가 우선이다.
		if (closed) {
			paymentGuard.requirePurchaseStartAllowed(recruitment);
		}
		boolean hasOtherParticipants = participationRepository.existsByRecruitmentIdAndMemberIdNot(recruitmentId,
				memberId);
		PurchasePayments payments = purchasePaymentService.load(recruitment);
		// 결제 필수 모집은 담당자만 있어도 결제 완료 참여자 없음으로 본다(D4). 결제 필수가 아니면 기존 NO_OTHER_PARTICIPANTS.
		if (closed) {
			purchasePaymentService.requirePaidParticipants(payments);
		}
		recruitment.startPurchase(now, hasOtherParticipants);
		if (payments.paymentRequired()) {
			List<Participation> participations = participationRepository.findAllWithMemberAndItems(recruitmentId);
			purchasePaymentService.excludeUnpaid(payments, participations);
			// 구매 대상에서 제외된 참여의 기여 포인트 예약을 같은 트랜잭션에서 반환한다(Task 10-1).
			contributionPointService.returnUnpaid(recruitment, participations.stream()
					.filter(participation -> !payments.isTarget(participation.getMember().getId())).toList());
		}
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	/**
	 * 검증 순서: 요청 규칙(400) → 잠금·존재(404) → 담당자(403) → 논리 상태 PURCHASING(409) → 품목 소속(400)
	 * → 주문 수량 상한(400). 한 줄이라도 거부되면 전체가 롤백된다.
	 */
	@Transactional
	public PurchaseSheetResponse recordItems(Long memberId, Long recruitmentId, PurchaseItemsRequest request) {
		List<PurchaseLine> lines = PurchaseRequestPolicy.validate(request.toLines());
		Recruitment recruitment = lockPurchasing(recruitmentId, memberId);
		List<Participation> participations = participationRepository.findAllWithMemberAndItems(recruitmentId);
		PurchasePayments payments = purchasePaymentService.load(recruitment);
		Map<Long, OrderItem> items = new HashMap<>();
		Map<Long, Participation> owners = new HashMap<>();
		for (Participation participation : participations) {
			for (OrderItem item : participation.getItems()) {
				items.put(item.getId(), item);
				owners.put(item.getId(), participation);
			}
		}
		if (lines.stream().anyMatch(line -> !items.containsKey(line.orderItemId()))) {
			throw new BusinessException(ErrorCode.INVALID_PURCHASE_TARGET);
		}
		// 결제 미완료로 제외된 참여자의 품목은 수정할 수 없다(D17).
		lines.forEach(line -> purchasePaymentService.requireTarget(payments, owners.get(line.orderItemId())));
		// 참여별로 요청의 품목 변경을 모은 뒤 한 번에 적용한다. 금액 상태는 참여의 최종 수량으로 한 번 판단한다(Task 6-3).
		Map<Participation, List<Participation.ItemPurchase>> byOwner = new LinkedHashMap<>();
		for (PurchaseLine line : lines) {
			byOwner.computeIfAbsent(owners.get(line.orderItemId()), owner -> new java.util.ArrayList<>())
					.add(new Participation.ItemPurchase(items.get(line.orderItemId()), line.actualQuantity(),
							line.shortageReason()));
		}
		byOwner.forEach(Participation::recordPurchases);
		return PurchaseSheetResponse.of(recruitment, participations, payments);
	}

	/** 예외 결과(일부 구매, 미구매)가 있으면 overwrite가 true일 때만 덮어쓴다(G6). 확정하지 않는다. */
	@Transactional
	public PurchaseSheetResponse applyAll(Long memberId, Long recruitmentId, ApplyAllRequest request) {
		Recruitment recruitment = lockPurchasing(recruitmentId, memberId);
		List<Participation> participations = participationRepository.findAllWithMemberAndItems(recruitmentId);
		PurchasePayments payments = purchasePaymentService.load(recruitment);
		// 결제 미완료로 제외된 참여자는 일괄 반영과 예외 결과 확인에서 건너뛴다(D17).
		List<Participation> targets = targets(participations, payments);
		if (!request.overwrite() && targets.stream().anyMatch(Participation::hasPurchaseExceptions)) {
			throw new BusinessException(ErrorCode.PURCHASE_EXCEPTIONS_EXIST);
		}
		targets.forEach(Participation::applyNormalPurchase);
		return PurchaseSheetResponse.of(recruitment, participations, payments);
	}

	/**
	 * 검증 순서: 요청 규칙(400) → 잠금·존재(404) → 담당자(403) → 논리 상태 PURCHASING(409) → 참여 소속(400)
	 * → 담당자 본인·자동 0원 대상 아님(409) → (결제 필수, 수동 금액) 결제 금액 이하(409). 한 줄이라도 거부되면 전체가 롤백된다.
	 * 금액이 null이면 수동 금액을 지우고 자동 계산 금액으로 되돌린다. 자동 계산 금액은 결제 금액을 넘지 않는다.
	 */
	@Transactional
	public PurchaseSheetResponse saveAmounts(Long memberId, Long recruitmentId, PurchaseAmountsRequest request) {
		List<AmountLine> lines = PurchaseRequestPolicy.validateAmounts(request.toLines());
		Recruitment recruitment = lockPurchasing(recruitmentId, memberId);
		List<Participation> participations = participationRepository.findAllWithMemberAndItems(recruitmentId);
		PurchasePayments payments = purchasePaymentService.load(recruitment);
		Map<Long, Participation> byId = new HashMap<>();
		participations.forEach(participation -> byId.put(participation.getId(), participation));
		if (lines.stream().anyMatch(line -> !byId.containsKey(line.participationId()))) {
			throw new BusinessException(ErrorCode.INVALID_PURCHASE_TARGET);
		}
		for (AmountLine line : lines) {
			Participation participation = byId.get(line.participationId());
			// PAY-10: 담당자 본인에게는 금액을 설정하지 않는다(I7).
			if (PurchaseConditions.isHost(participation, memberId)) {
				throw new BusinessException(ErrorCode.AMOUNT_NOT_EDITABLE);
			}
			Integer amount = line.requestedAmount();
			if (amount == null) {
				participation.resetRequestedAmount();
				continue;
			}
			// 결제 필수 모집은 요청 금액이 결제 금액을 넘을 수 없다(D6). 초과분은 서비스 밖에서 협의한다.
			purchasePaymentService.requireWithinPaid(payments, participation, amount);
			participation.enterRequestedAmount(amount);
		}
		return PurchaseSheetResponse.of(recruitment, participations, payments);
	}

	/**
	 * 구매 시트와 같은 평가로 확정 조건을 고정 순서로 검사하고 첫 조건의 오류를 반환한다(G11). 통과하면 비담당 참여자의 적용
	 * 금액(수동 금액, 없으면 자동 계산 금액. 전량 미구매는 0)을 저장하고 확정한다. 확정 후에는 구매 API와 주문 API가 상태 검사로 모든 변경을 막는다.
	 *
	 * <p>결제 필수 모집은 확정 조건을 구매 대상만으로 평가하고, 상태를 바꾸기 전에 결제 공급자 일치를 확인한다(503). 같은 트랜잭션에서
	 * 차액 환불과 정산 대기를 예약하고, 커밋한 뒤 트랜잭션 밖에서 환불을 실행한다. 환불 결과와 관계없이 확정은 유지된다.
	 */
	public PurchaseSheetResponse confirm(Long memberId, Long recruitmentId) {
		return confirm(memberId, recruitmentId, new PurchaseConfirmRequest.Manual());
	}

	/**
	 * 확정 모드를 받는 확정(Task 8-5b). 수동 확정은 기존과 같다. AI 활용 확정은 기존 조건과 결제 공급자 확인을 모두 통과한 뒤
	 * 영수증 분석 조건(최신 유효 성공본, 버전, 재분석 없음, 검토 완료)을 검사한다. 어느 경로든 확정 경로와 분석 활용 여부를
	 * 같은 트랜잭션에 기록하고, AI 활용이면 분석의 사용 시각도 기록한다. 환불·정산·포인트 처리 순서는 그대로다.
	 */
	public PurchaseSheetResponse confirm(Long memberId, Long recruitmentId, PurchaseConfirmRequest mode) {
		Confirmed confirmed = transactionTemplate.execute(status -> {
			Recruitment recruitment = lockPurchasing(recruitmentId, memberId);
			List<Participation> participations = participationRepository.findAllWithMemberAndItems(recruitmentId);
			PurchasePayments payments = purchasePaymentService.load(recruitment);
			List<ConfirmBlocker> blockers = PurchaseConditions.unmet(memberId, targets(participations, payments));
			if (!blockers.isEmpty()) {
				throw new BusinessException(blockers.getFirst().getErrorCode());
			}
			purchasePaymentService.requireProviderForConfirm(payments);
			Instant now = now();
			ReceiptAnalysis used = switch (mode) {
				case PurchaseConfirmRequest.Manual manual -> null;
				case PurchaseConfirmRequest.AiAssisted ai -> receiptAnalysisEdits.requireAiConfirmable(recruitment,
						ai.receiptRevision(), ai.analysisId(), ai.comparisonVersion(), ai.editVersion(), now);
			};
			participations.stream().filter(participation -> !PurchaseConditions.isHost(participation, memberId))
					.forEach(Participation::settleRequestedAmount);
			recruitment.confirmPurchase(now);
			if (used == null) {
				recruitment.recordConfirmSummary(ConfirmPath.MANUAL, receiptAnalysisEdits.manualUsage(recruitmentId));
			} else {
				used.markUsed(now);
				recruitment.recordConfirmSummary(ConfirmPath.AI_ASSISTED, AnalysisUsage.USED);
			}
			// 구매가 끝났으므로 진행 중인 영수증 분석은 결과를 반영하지 않는다(Task 8-6).
			receiptAnalysisInvalidator.onPurchaseEnded(recruitmentId, now);
			List<Long> refunds = purchasePaymentService.reserveOnConfirm(payments, participations, now);
			// 정산 몫이 생기지 않은(요청 금액 0원) 참여의 기여 포인트 예약을 반환한다. 양수 몫은 A7까지 유지한다(Task 10-1).
			contributionPointService.returnWithoutSettlement(recruitment, participations);
			return new Confirmed(PurchaseSheetResponse.of(recruitment, participations, payments), refunds);
		});
		refundService.execute(recruitmentId, confirmed.refunds());
		return confirmed.sheet();
	}

	/** 일반 픽업 완료와 전달할 음료 없는 종료는 같은 행위다(보완 2). 구분은 응답의 nothingToDeliver로 계산한다. */
	@Transactional
	public PurchaseSheetResponse complete(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		recruitment.complete(now());
		return PurchaseSheetResponse.of(recruitment, participationRepository.findAllWithMemberAndItems(recruitmentId),
				purchasePaymentService.load(recruitment));
	}

	/** 담당자만 본다. 잠그지 않는다. 쿼리는 모집, 참여·회원·품목, 옵션 배치의 3개다. */
	@Transactional(readOnly = true)
	public PurchaseSheetResponse getSheet(Long memberId, Long recruitmentId) {
		Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		requireHost(recruitment, memberId);
		if (!SHEET_VISIBLE.contains(recruitment.statusAt(now()))) {
			throw new BusinessException(ErrorCode.PURCHASE_NOT_IN_PROGRESS);
		}
		return PurchaseSheetResponse.of(recruitment, participationRepository.findAllWithMemberAndItems(recruitmentId),
				purchasePaymentService.load(recruitment));
	}

	/** 구매 대상 참여(결제 필수가 아니면 전원). */
	private static List<Participation> targets(List<Participation> participations, PurchasePayments payments) {
		return participations.stream()
				.filter(participation -> payments.isTarget(participation.getMember().getId())).toList();
	}

	private record Confirmed(PurchaseSheetResponse sheet, List<Long> refunds) {
	}

	private Recruitment lockPurchasing(Long recruitmentId, Long memberId) {
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		recruitment.requirePurchasing(now());
		return recruitment;
	}

	private Recruitment lockHostedBy(Long recruitmentId, Long memberId) {
		Recruitment recruitment = recruitmentRepository.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		requireHost(recruitment, memberId);
		return recruitment;
	}

	private static void requireHost(Recruitment recruitment, Long memberId) {
		if (!recruitment.isHostedBy(memberId)) {
			throw new BusinessException(ErrorCode.ACCESS_DENIED);
		}
	}

	/** DATETIME(6)에 맞춰 마이크로초로 자른다. 모집 서비스와 같은 정밀도다. */
	private Instant now() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

}
