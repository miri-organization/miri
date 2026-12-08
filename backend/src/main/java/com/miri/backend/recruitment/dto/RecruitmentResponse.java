package com.miri.backend.recruitment.dto;

import java.time.Instant;

import org.jspecify.annotations.Nullable;

import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;

/**
 * 상세 응답. 담당자와 카페가 로딩되어 있어야 한다. 회원 ID와 이메일은 응답하지 않는다.
 */
public record RecruitmentResponse(
		Long recruitmentId,
		String title,
		CafeSummary cafe,
		String pickupPlace,
		Instant deadlineAt,
		Instant expectedReturnAt,
		int maxQuantity,
		int orderedQuantity,
		int remainingQuantity,
		RecruitmentStatus status,
		String hostNickname,
		ViewerRole viewerRole,
		Instant createdAt,
		@Nullable Instant closedAt,
		@Nullable Instant purchaseStartedAt,
		@Nullable Instant confirmedAt,
		@Nullable Instant completedAt,
		@Nullable Instant cancelledAt,
		@Nullable String cancelReason,
		@Nullable Notice notice,
		boolean paymentRequired) {

	public static RecruitmentResponse of(Recruitment recruitment, ViewerRole viewerRole, Instant now) {
		// 취소 사유는 담당자와 참여자에게만 보인다(권한표 5장). 취소 상태가 아니면 값이 없다.
		boolean related = viewerRole == ViewerRole.HOST || viewerRole == ViewerRole.PARTICIPANT;
		String cancelReason = related ? recruitment.getCancelReason() : null;
		// 공지는 담당자와 참여자에게만 보인다(NTC-07, BP-18). 공개 기본 정보에 넣지 않는다.
		Notice notice = related ? Notice.of(recruitment) : null;
		return new RecruitmentResponse(recruitment.getId(), recruitment.getTitle(),
				CafeSummary.from(recruitment.getCafe()), recruitment.getPickupPlace(), recruitment.getDeadlineAt(),
				recruitment.getExpectedReturnAt(), recruitment.getMaxQuantity(), recruitment.getOrderedQuantity(),
				recruitment.getMaxQuantity() - recruitment.getOrderedQuantity(), recruitment.statusAt(now),
				recruitment.getHost().getNickname(), viewerRole, recruitment.getCreatedAt(),
				recruitment.closedAtView(now), recruitment.getPurchaseStartedAt(), recruitment.getConfirmedAt(),
				recruitment.getCompletedAt(), recruitment.getCancelledAt(), cancelReason, notice,
				// 결제 필수 여부는 공개 정보다. 참여 전에 결제가 필요한 모집인지 알 수 있어야 한다.
				recruitment.isPaymentRequired());
	}

	/** 현재 공지와 마지막 등록·수정 시각(NTC-06). */
	public record Notice(String body, Instant updatedAt) {

		static @Nullable Notice of(Recruitment recruitment) {
			String body = recruitment.getNoticeBody();
			Instant updatedAt = recruitment.getNoticeUpdatedAt();
			return body == null || updatedAt == null ? null : new Notice(body, updatedAt);
		}

	}

	/** 화면 표시용이며 서버는 요청마다 권한을 다시 검사한다. 담당자는 본인 주문이 있어도 HOST다. */
	public enum ViewerRole {
		GUEST, MEMBER, PARTICIPANT, HOST
	}

}
