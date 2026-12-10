package com.miri.backend.participation.service;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.contribution.service.ContributionPointService;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.repository.MemberRepository;
import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderLine;
import com.miri.backend.participation.domain.OrderRequestPolicy;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.dto.MyOrderResponse;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.participation.service.OrderCatalog.Choices;
import com.miri.backend.payment.service.PaymentGuard;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 내 주문 저장과 철회. 모집 도메인과 같이 트랜잭션의 첫 DB 작업으로 모집글 행을 잠그고 그 뒤에 현재 시각을 읽는다.
 * 모든 검사를 품목 변경보다 먼저 하며, 실패하면 예외로 전체가 롤백된다.
 */
@Service
@RequiredArgsConstructor
public class ParticipationService {

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final MemberRepository memberRepository;

	private final OrderCatalog orderCatalog;

	private final PaymentGuard paymentGuard;

	private final ContributionPointService contributionPointService;

	private final Clock clock;

	/**
	 * 검증 순서: 요청 규칙(400) → 잠금·존재(404) → 논리 상태(409) → 늘어나는 조합의 카페 판매 여부(409)와 메뉴·옵션(400)
	 * → 정원(409) → (결제 필수 모집의 비담당 신규 참여) 기여 포인트(409). 처음 주문하면 참여가 생긴다(BP-03).
	 *
	 * <p>기여 포인트 1P 예약은 참여 저장과 같은 트랜잭션에서 한다(Task 10-1). 예약이 실패하면 주문도 롤백되고, 주문 저장이
	 * 실패하면 예약도 롤백된다. 포인트 계정이 아직 없으면 이 트랜잭션을 롤백하고 계정을 만든 뒤 다시 실행한다.
	 */
	public MyOrderResponse replaceMyOrder(Long memberId, Long recruitmentId, OrderRequest request) {
		return contributionPointService.executeWithAccounts(status -> replaceInTransaction(memberId, recruitmentId, request));
	}

	private MyOrderResponse replaceInTransaction(Long memberId, Long recruitmentId, OrderRequest request) {
		// 입력 변환과 검증도 트랜잭션 콜백 안에서 한다. 바깥 트랜잭션에 합류했을 때 잘못된 입력이면 기존 @Transactional처럼
		// 그 트랜잭션을 롤백 전용으로 표시한다. DB를 쓰지 않으므로 모집글 행 잠금은 여전히 트랜잭션의 첫 DB 동작이다.
		List<OrderLine> lines = request.toLines();
		OrderRequestPolicy.validate(lines);
		Recruitment recruitment = lock(recruitmentId);
		recruitment.requireOpen(now());
		// 결제 필수 모집에서 결제·승인·취소 처리 중이면 주문을 바꿀 수 없다(결제 정책 3장, D5).
		paymentGuard.requireOrderChangeAllowed(recruitment, memberId);
		Participation participation = participationRepository.findWithItems(recruitmentId, memberId).orElse(null);
		Map<OrderCombination, OrderItem> existing = participation == null ? Map.of()
				: participation.getItems().stream()
						.collect(Collectors.toMap(OrderItem::combination, Function.identity()));

		// 새 조합과 수량이 늘어난 기존 조합만 주문 증가로 보고 검사한다. 감소와 유지는 판매 중단 후에도 허용한다(CAT-06).
		List<OrderLine> growing = lines.stream().filter(line -> {
			OrderItem item = existing.get(line.combination());
			return item == null || line.quantity() > item.getQuantity();
		}).toList();
		Choices choices = null;
		if (!growing.isEmpty()) {
			if (!recruitment.getCafe().isActive()) {
				throw new BusinessException(ErrorCode.CAFE_NOT_ORDERABLE);
			}
			choices = orderCatalog.load(growing.stream().map(OrderLine::menuId).distinct().toList());
			for (OrderLine line : growing) {
				choices.validate(recruitment.getCafe().getId(), line, !existing.containsKey(line.combination()));
			}
		}

		int mine = lines.stream().mapToInt(OrderLine::quantity).sum();
		int previous = participation == null ? 0 : participation.totalQuantity();
		recruitment.changeOrderedQuantity(recruitment.getOrderedQuantity() - previous + mine);

		// 기존 조합은 수량만 바꾸고 스냅샷을 유지한다(P4). 새 조합만 현재 가격으로 만든다.
		Map<OrderCombination, Integer> kept = new LinkedHashMap<>();
		List<OrderItem> created = new java.util.ArrayList<>();
		for (OrderLine line : lines) {
			if (existing.containsKey(line.combination())) {
				kept.put(line.combination(), line.quantity());
			}
			else {
				created.add(choices.create(line));
			}
		}
		boolean newParticipation = participation == null;
		if (newParticipation) {
			participation = Participation.create(recruitment, memberRepository.getReferenceById(memberId));
			participation.replaceItems(kept, created);
			participationRepository.save(participation);
		}
		else {
			participation.replaceItems(kept, created);
		}
		// 새 품목의 ID를 응답하기 위해 반영한다.
		participationRepository.flush();
		if (newParticipation) {
			// 새 참여만 예약한다. 기존 주문 수정·재결제와 철회 전 참여는 다시 예약하지 않는다(설계 §7).
			contributionPointService.reserveForNewParticipation(recruitment, participation);
		}
		return MyOrderResponse.of(recruitmentId, participation);
	}

	/** 철회는 참여와 품목을 지운다(P3). 판매 중단 카페에서도 할 수 있다. 이 참여의 기여 포인트 예약은 같은 트랜잭션에서 반환한다. */
	@Transactional
	public void withdraw(Long memberId, Long recruitmentId) {
		Recruitment recruitment = lock(recruitmentId);
		recruitment.requireOpen(now());
		paymentGuard.requireOrderChangeAllowed(recruitment, memberId);
		Participation participation = participationRepository.findWithItems(recruitmentId, memberId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND));
		recruitment.changeOrderedQuantity(recruitment.getOrderedQuantity() - participation.totalQuantity());
		contributionPointService.returnOnWithdraw(recruitment, participation);
		participationRepository.delete(participation);
	}

	private Recruitment lock(Long recruitmentId) {
		return recruitmentRepository.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
	}

	private Instant now() {
		return Instant.now(clock);
	}

}
