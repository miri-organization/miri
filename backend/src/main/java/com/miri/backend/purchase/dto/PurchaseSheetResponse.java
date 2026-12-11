package com.miri.backend.purchase.dto;

import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;

import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.OrderItemOption;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.domain.PurchaseResult;
import com.miri.backend.payment.domain.Payment;
import com.miri.backend.payment.domain.PurchasePayments;
import com.miri.backend.purchase.domain.ConfirmBlocker;
import com.miri.backend.purchase.domain.PurchaseConditions;
import com.miri.backend.recruitment.domain.AnalysisUsage;
import com.miri.backend.recruitment.domain.ConfirmPath;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 담당자 구매 시트(구매 정책 7장, G10). 참여자는 닉네임과 담당자 여부로만 표시하고 회원 ID와 이메일은 응답하지 않는다.
 * 이름과 가격은 주문 시점 스냅샷이다.
 *
 * <p>결제 필수 모집(D17): {@code participants}는 구매 대상(담당자와 결제를 마친 참여자)만, {@code excludedParticipants}는 결제
 * 미완료로 제외된 참여자의 주문 이력이다. 수량 합계, 확정 조건, 전달할 음료 없음, {@code targetParticipantCount}는 구매 대상
 * 기준이다. 결제 필수가 아니면 제외자가 없고 기존과 같다.
 *
 * <p>{@code confirmPath}, {@code analysisUsage}는 확정 경로와 분석 활용 여부이며 확정 전에는 null이다(Task 8-5b).
 */
public record PurchaseSheetResponse(Long recruitmentId, RecruitmentStatus status, List<Participant> participants,
		int totalQuantity, int totalActualQuantity, List<ConfirmBlocker> blockers, boolean nothingToDeliver,
		List<ExcludedParticipant> excludedParticipants, int targetParticipantCount, @Nullable ConfirmPath confirmPath,
		@Nullable AnalysisUsage analysisUsage) {

	/** 결제 필수가 아닌 모집의 구매 시트. */
	public static PurchaseSheetResponse of(Recruitment recruitment, List<Participation> participations) {
		return of(recruitment, participations, PurchasePayments.notRequired());
	}

	/** 참여는 참여 순, 품목은 주문 순으로 정렬되어 있어야 한다. 회원과 품목이 로딩되어 있어야 한다. */
	public static PurchaseSheetResponse of(Recruitment recruitment, List<Participation> all, PurchasePayments payments) {
		Long hostId = recruitment.getHost().getId();
		List<Participation> participations = all.stream()
				.filter(participation -> payments.isTarget(participation.getMember().getId())).toList();
		List<ExcludedParticipant> excluded = all.stream()
				.filter(participation -> !payments.isTarget(participation.getMember().getId()))
				.map(ExcludedParticipant::of).toList();
		List<Participant> participants = participations.stream()
				.map(participation -> Participant.of(participation, PurchaseConditions.isHost(participation, hostId),
						recruitment.isPurchaseConfirmed(), payments.payment(participation.getMember().getId()).orElse(null)))
				.toList();
		List<OrderItem> items = participations.stream().flatMap(participation -> participation.getItems().stream())
				.toList();
		int totalActualQuantity = items.stream().map(OrderItem::getActualQuantity).filter(Objects::nonNull)
				.mapToInt(Integer::intValue).sum();
		// 확정 조건은 구매 진행 중에만 의미가 있다.
		List<ConfirmBlocker> blockers = recruitment.getStatus() == RecruitmentStatus.PURCHASING
				? PurchaseConditions.unmet(hostId, participations)
				: List.of();
		// 전달할 음료 없음은 확정 이후에만 의미가 있다(J3).
		boolean nothingToDeliver = recruitment.isPurchaseConfirmed()
				&& PurchaseConditions.nothingToDeliver(hostId, participations);
		return new PurchaseSheetResponse(recruitment.getId(), recruitment.getStatus(), participants,
				items.stream().mapToInt(OrderItem::getQuantity).sum(), totalActualQuantity, blockers, nothingToDeliver,
				excluded, participants.size(), recruitment.getConfirmPath(), recruitment.getAnalysisUsage());
	}

	/**
	 * {@code requestedAmount}는 적용 금액이다. 구매 진행 중에는 수동 금액이 있으면 그 값, 없으면 자동 계산 금액
	 * ({@code referenceAmount}와 같다)이고, 자동 계산 금액이 상한(1,000,000원)을 넘으면 null(직접 입력 필요)이다. 자동 0원
	 * (전량 미구매 비담당 참여자)은 0이다(보완 1). 확정 이후에는 저장된 확정 금액이다. 담당자의 금액은 항상 null이다.
	 * {@code amountManual}은 담당자가 자동 계산 금액 대신 직접 고친 금액인지다(확정 이후에는 확정 금액이 자동 계산 금액과 다른지).
	 * {@code referenceAmount}는 기록된 실제 수량 × 스냅샷 한 잔 가격의 합(자동 계산 금액)이며 저장하지 않는다(I6).
	 * {@code paidAmount}는 결제 필수 모집의 결제 금액으로 요청 금액의 상한이다(D6, 구매 진행 중에는 환불 예약이 없다).
	 * {@code partialCancelable}이 false면 차액 환불을 할 수 없어 요청 금액이 결제 금액보다 작으면 정산이 보류된다(D7).
	 * 결제가 없는 참여자(담당자, 결제 필수가 아닌 모집)는 둘 다 null이다.
	 */
	public record Participant(Long participationId, String nickname, boolean host, List<Item> items,
			@Nullable Integer requestedAmount, boolean autoZeroAmount, boolean amountManual,
			boolean amountRecheckRequired, long referenceAmount, @Nullable Integer paidAmount,
			@Nullable Boolean partialCancelable) {

		static Participant of(Participation participation, boolean host, boolean confirmed, @Nullable Payment payment) {
			boolean autoZero = !host && participation.isFullyUnpurchased();
			long auto = participation.autoRequestedAmount();
			Integer stored = participation.getRequestedAmount();
			Integer requested;
			boolean manual;
			if (host) {
				requested = null;
				manual = false;
			}
			else if (confirmed) {
				requested = stored;
				manual = stored != null && stored != auto;
			}
			else if (autoZero) {
				requested = 0;
				manual = false;
			}
			else if (stored != null) {
				requested = stored;
				manual = true;
			}
			else {
				requested = PurchaseConditions.needsManualAmount(participation) ? null : Math.toIntExact(auto);
				manual = false;
			}
			return new Participant(participation.getId(), participation.getMember().getNickname(), host,
					participation.getItems().stream().map(Item::from).toList(), requested, autoZero, manual,
					participation.isAmountRecheckRequired(), auto, payment == null ? null : payment.getAmount(),
					payment == null ? null : payment.getPartialCancelable());
		}

	}

	/** 결제 미완료로 구매에서 제외된 참여자의 주문 이력(D4, D17). 품목은 실제 수량 0, 사유 "결제 미완료"로 기록돼 있다. */
	public record ExcludedParticipant(Long participationId, String nickname, List<Item> items, ExclusionReason reason) {

		static ExcludedParticipant of(Participation participation) {
			return new ExcludedParticipant(participation.getId(), participation.getMember().getNickname(),
					participation.getItems().stream().map(Item::from).toList(), ExclusionReason.UNPAID);
		}

	}

	public enum ExclusionReason {
		/** 구매 시작 때 결제를 마치지 않음. */
		UNPAID
	}

	@Schema(name = "PurchaseSheetResponseItem")
	public record Item(Long orderItemId, Long menuId, String menuName, List<Option> options, int unitPrice, int quantity,
			@Nullable Integer actualQuantity, @Nullable String shortageReason, PurchaseResult result) {

		static Item from(OrderItem item) {
			return new Item(item.getId(), item.getMenu().getId(), item.getMenuName(),
					item.getOptions().stream().map(Option::from).toList(), item.getUnitPrice(), item.getQuantity(),
					item.getActualQuantity(), item.getShortageReason(), item.purchaseResult());
		}

	}

	@Schema(name = "PurchaseSheetResponseOption")
	public record Option(Long optionId, String groupName, String optionName, int extraPrice) {

		static Option from(OrderItemOption option) {
			return new Option(option.getMenuOptionId(), option.getGroupName(), option.getOptionName(),
					option.getExtraPrice());
		}

	}

}
