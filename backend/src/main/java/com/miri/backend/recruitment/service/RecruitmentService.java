package com.miri.backend.recruitment.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.cafe.domain.Cafe;
import com.miri.backend.cafe.repository.CafeRepository;
import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.payment.PaymentProperties;
import com.miri.backend.payment.service.PaymentGuard;
import com.miri.backend.payment.service.PurchasePaymentService;
import com.miri.backend.payment.service.RefundService;
import com.miri.backend.receipt.service.ReceiptAnalysisInvalidator;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentContent;
import com.miri.backend.recruitment.domain.RecruitmentPolicy;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.ExpectedReturnRequest;
import com.miri.backend.recruitment.dto.NoticeRequest;
import com.miri.backend.recruitment.dto.RecruitmentListResponse;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.dto.RecruitmentResponse;
import com.miri.backend.recruitment.dto.RecruitmentResponse.ViewerRole;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 모집 정책 12.4의 검증 순서를 따른다. 수정·마감·취소는 모집글 행을 먼저 잠그고, 그 뒤에 현재 시각을 읽는다.
 * 거부되는 요청은 예외로 롤백되므로 상태를 저장하지 않는다. 조회는 상태를 저장하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class RecruitmentService {

	private static final int MAX_PAGE_SIZE = 50;

	private static final java.util.Set<RecruitmentStatus> CANCELLABLE = java.util.EnumSet.of(RecruitmentStatus.OPEN,
			RecruitmentStatus.CLOSED, RecruitmentStatus.PURCHASING);

	private static final List<RecruitmentStatus> PROGRESSING = List.of(RecruitmentStatus.CLOSED,
			RecruitmentStatus.PURCHASING, RecruitmentStatus.PURCHASE_CONFIRMED);

	private final RecruitmentRepository recruitmentRepository;

	private final CafeRepository cafeRepository;

	private final MemberRepository memberRepository;

	private final ParticipationRepository participationRepository;

	private final PaymentProperties paymentProperties;

	private final PaymentGuard paymentGuard;

	private final PurchasePaymentService purchasePaymentService;

	private final RefundService refundService;

	private final ContributionPointService contributionPointService;

	private final ReceiptAnalysisInvalidator receiptAnalysisInvalidator;

	private final TransactionTemplate transactionTemplate;

	private final Clock clock;

	@Transactional
	public RecruitmentResponse create(Long memberId, RecruitmentRequest request) {
		RecruitmentContent content = content(request);
		Instant now = now();
		RecruitmentPolicy.deadline(content.deadlineAt(), now);
		Cafe cafe = activeCafe(request.cafeId());
		// 세션의 회원은 삭제되지 않으므로(회원 탈퇴 제외) 조회 없이 참조만 둔다.
		Member host = memberRepository.getReferenceById(memberId);
		// 결제 필수 여부는 생성 시점의 설정으로 고정한다(결제 정책 2장, D3).
		Recruitment recruitment = recruitmentRepository
				.save(Recruitment.create(host, cafe, content, paymentProperties.enabled()));
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	@Transactional(readOnly = true)
	public RecruitmentListResponse list(String scope, int page, int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		Instant now = now();
		PageRequest pageable = PageRequest.of(page, size);
		Slice<Recruitment> slice = switch (scope) {
			case "open" -> recruitmentRepository.findOpen(RecruitmentStatus.OPEN, now, pageable);
			case "ongoing" -> recruitmentRepository.findOngoing(PROGRESSING, RecruitmentStatus.OPEN, now, pageable);
			default -> throw new BusinessException(ErrorCode.INVALID_INPUT);
		};
		return RecruitmentListResponse.of(slice, now);
	}

	@Transactional(readOnly = true)
	public RecruitmentResponse get(Long recruitmentId, @Nullable Long viewerId) {
		Recruitment recruitment = recruitmentRepository.findDetail(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		return RecruitmentResponse.of(recruitment, viewerRole(recruitment, viewerId), now());
	}

	@Transactional
	public RecruitmentResponse update(Long memberId, Long recruitmentId, RecruitmentRequest request) {
		RecruitmentContent content = content(request);
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		recruitment.requireOpen(now);
		RecruitmentPolicy.deadline(content.deadlineAt(), now);
		Cafe cafe = recruitment.getCafe();
		boolean cafeChanged = !cafe.getId().equals(request.cafeId());
		if (cafeChanged) {
			cafe = activeCafe(request.cafeId());
			// M7: 주문이 하나라도 있으면 기존 주문이 이전 카페의 메뉴를 가리키게 된다.
			// 참여에는 품목이 항상 1개 이상이고 ordered_quantity는 품목 변경과 같은 트랜잭션에서 갱신되므로 주문 존재와 같다.
			if (recruitment.getOrderedQuantity() > 0) {
				throw new BusinessException(ErrorCode.CAFE_CANNOT_BE_CHANGED);
			}
		}
		// BP-06: 담당자 외 참여자가 있으면 장소 변경과 마감 단축을 막는다. 바뀐 항목만 검사한다.
		boolean placeChanged = !content.pickupPlace().equals(recruitment.getPickupPlace());
		boolean deadlineShortened = content.deadlineAt().isBefore(recruitment.getDeadlineAt());
		if ((placeChanged || deadlineShortened)
				&& participationRepository.existsByRecruitmentIdAndMemberIdNot(recruitmentId, memberId)) {
			throw new BusinessException(
					placeChanged ? ErrorCode.RECRUITMENT_HAS_PARTICIPANTS : ErrorCode.DEADLINE_CANNOT_BE_SHORTENED);
		}
		if (content.maxQuantity() < recruitment.getOrderedQuantity()) {
			throw new BusinessException(ErrorCode.MAX_QUANTITY_BELOW_ORDERED);
		}
		recruitment.update(cafe, content);
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	@Transactional
	public RecruitmentResponse close(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		recruitment.close(now);
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	/**
	 * 모집 취소. 결제 필수 모집은 상태를 바꾸기 전에 승인 처리 중(409)과 결제 공급자 일치(503)를 확인하고, 같은 트랜잭션에서 유효 결제의
	 * 남은 금액 전액 환불을 예약한다(설계서 9.5.7). 커밋한 뒤 트랜잭션 밖에서 환불을 실행하며, 환불 결과와 관계없이 취소는 유지된다.
	 * 기여 포인트 예약은 같은 트랜잭션에서 반환한다(Task 10-1). PG 환불 성공 여부와 무관하다.
	 */
	public RecruitmentResponse cancel(Long memberId, Long recruitmentId, CancelRequest request) {
		String reason = RecruitmentPolicy.cancelReason(request.reason());
		Cancelled cancelled = transactionTemplate.execute(status -> cancelInTransaction(memberId, recruitmentId, reason,
				request));
		refundService.execute(recruitmentId, cancelled.refunds());
		return cancelled.response();
	}

	private Cancelled cancelInTransaction(Long memberId, Long recruitmentId, String reason, CancelRequest request) {
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		// 결제 필수 모집은 승인 처리 중이면 일시 제한한다(D21). 취소할 수 없는 상태의 오류가 우선이다.
		if (CANCELLABLE.contains(recruitment.statusAt(now))) {
			paymentGuard.requireCancelAllowed(recruitment);
		}
		if (recruitment.statusAt(now) == RecruitmentStatus.PURCHASING) {
			// 구매 정책 9장: 기록된 구매가 있으면 확인 여부와 관계없이 취소할 수 없으므로 먼저 검사한다(I8).
			if (participationRepository.existsPurchasedItem(recruitmentId)) {
				throw new BusinessException(ErrorCode.PURCHASE_RECORDED);
			}
			if (!Boolean.TRUE.equals(request.confirmNoPurchase())) {
				throw new BusinessException(ErrorCode.NO_PURCHASE_NOT_CONFIRMED);
			}
			purchasePaymentService.requireProviderForCancel(recruitment);
			recruitment.cancelPurchasing(reason, now);
			receiptAnalysisInvalidator.onPurchaseEnded(recruitmentId, now);
		}
		else {
			if (CANCELLABLE.contains(recruitment.statusAt(now))) {
				purchasePaymentService.requireProviderForCancel(recruitment);
			}
			recruitment.cancel(reason, now);
		}
		List<Long> refunds = purchasePaymentService.reserveOnCancel(recruitment);
		contributionPointService.returnOnCancel(recruitment);
		return new Cancelled(RecruitmentResponse.of(recruitment, ViewerRole.HOST, now), refunds);
	}

	private record Cancelled(RecruitmentResponse response, List<Long> refunds) {
	}

	/**
	 * 공지 교체(공지·내 활동 정책 2.3). 검증 순서: 공지 규칙(400) → 잠금·존재(404) → 담당자(403) → 종료 전(409).
	 * 참여·품목은 읽지 않으므로 모집글 행 잠금만 쓴다.
	 */
	@Transactional
	public RecruitmentResponse updateNotice(Long memberId, Long recruitmentId, NoticeRequest request) {
		String body = RecruitmentPolicy.notice(request.body());
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		recruitment.updateNotice(body, now);
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	/**
	 * 예상 복귀 시각 변경(공지·내 활동 정책 3장). 검증 순서: 잠금·존재(404) → 담당자(403) → 종료 전(409)
	 * → 잠금 뒤 논리 상태에 따른 범위(400). 현재 시각을 잠금 뒤에 읽으므로 대기 중 마감이 지나면 마감 이후 규칙을 쓴다.
	 */
	@Transactional
	public RecruitmentResponse changeExpectedReturn(Long memberId, Long recruitmentId, ExpectedReturnRequest request) {
		Instant expectedReturnAt = RecruitmentPolicy.truncate(request.expectedReturnAt().toInstant());
		Recruitment recruitment = lockHostedBy(recruitmentId, memberId);
		Instant now = now();
		recruitment.changeExpectedReturn(expectedReturnAt, now);
		return RecruitmentResponse.of(recruitment, ViewerRole.HOST, now);
	}

	/** 정책 12.4의 3단계. 현재 시각과 무관한 규칙만 검사한다. */
	private static RecruitmentContent content(RecruitmentRequest request) {
		String title = RecruitmentPolicy.title(request.title());
		String pickupPlace = RecruitmentPolicy.pickupPlace(request.pickupPlace());
		Instant deadlineAt = RecruitmentPolicy.truncate(request.deadlineAt().toInstant());
		Instant expectedReturnAt = RecruitmentPolicy.truncate(request.expectedReturnAt().toInstant());
		RecruitmentPolicy.expectedReturn(deadlineAt, expectedReturnAt);
		int maxQuantity = RecruitmentPolicy.maxQuantity(request.maxQuantity());
		return new RecruitmentContent(title, pickupPlace, deadlineAt, expectedReturnAt, maxQuantity);
	}

	private Recruitment lockHostedBy(Long recruitmentId, Long memberId) {
		Recruitment recruitment = recruitmentRepository.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		if (!recruitment.isHostedBy(memberId)) {
			throw new BusinessException(ErrorCode.ACCESS_DENIED);
		}
		return recruitment;
	}

	private Cafe activeCafe(Long cafeId) {
		return cafeRepository.findByIdAndActiveTrue(cafeId)
				.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_CAFE));
	}

	private ViewerRole viewerRole(Recruitment recruitment, @Nullable Long viewerId) {
		if (viewerId == null) {
			return ViewerRole.GUEST;
		}
		if (recruitment.isHostedBy(viewerId)) {
			return ViewerRole.HOST;
		}
		return participationRepository.existsByRecruitmentIdAndMemberId(recruitment.getId(), viewerId)
				? ViewerRole.PARTICIPANT
				: ViewerRole.MEMBER;
	}

	/** DATETIME(6)에 맞춰 마이크로초로 자른다. Auditing과 같은 정밀도다. */
	private Instant now() {
		return Instant.now(clock).truncatedTo(ChronoUnit.MICROS);
	}

}
