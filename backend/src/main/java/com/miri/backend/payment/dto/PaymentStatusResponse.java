package com.miri.backend.payment.dto;

import java.time.Instant;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.miri.backend.payment.domain.SettlementHoldReason;
import com.miri.backend.payment.domain.SettlementStatus;

/**
 * 담당자 결제 현황(A6, 설계서 7.1). 테스트 결제·모의 정산이며 실제 지급은 없다({@code testMode}). 회원 ID·이메일·결제 키는 응답하지
 * 않는다. 구매 대상(담당자와 결제를 마친 참여자)과 제외 참여자를 나눈다. 구매 시작 전에는 현재 결제 상태로 나눈 값이다.
 *
 * @param paidTotal 결제 완료된 금액 합계(환불 포함 전 금액)
 * @param refundTotal 완료가 확인된 환불 합계
 * @param refundPendingTotal 진행 중·결과 미확정 환불 합계
 * @param waitingTotal 정산 대기 몫 합계
 * @param onHoldTotal 정산 보류 몫 합계
 * @param releasedTotal 모의 정산 완료 몫 합계
 * @param confirmingCount 승인 처리 중인 참여자 수
 * @param receiptPendingCount 정산 몫이 있지만 아직 수령을 확인하지 않은 참여자 수("수령 확인 대기 N명", 설계서 9.5.8)
 */
public record PaymentStatusResponse(boolean testMode, List<Row> participants, List<Row> excludedParticipants,
		int paidTotal, int refundTotal, int refundPendingTotal, int waitingTotal, int onHoldTotal, int releasedTotal,
		int confirmingCount, int receiptPendingCount) {

	/**
	 * 참여자 한 명의 결제·환불·정산 상태.
	 *
	 * @param paymentState 화면 표시 상태(A4와 같다). 담당자는 {@code NOT_REQUIRED}
	 * @param partialCancelable 결제의 부분 취소 가능 여부. 결제가 없으면 null
	 * @param receivedAt 참여자가 수령을 확인한 시각. 담당자의 모집 완료와 별개다. 미수령 신고 사유는 응답하지 않는다
	 */
	public record Row(Long participationId, String nickname, boolean host, MyPaymentResponse.State paymentState,
			@Nullable Integer amount, int refundedAmount, int refundPendingAmount, boolean refundFailed,
			@Nullable Boolean partialCancelable, @Nullable SettlementStatus settlementStatus,
			@Nullable Integer settlementAmount, @Nullable SettlementHoldReason holdReason,
			@Nullable Instant receivedAt) {
	}

}
