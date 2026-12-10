package com.miri.backend.report.service;

import java.time.Clock;
import java.time.Instant;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.payment.domain.Settlement;
import com.miri.backend.payment.repository.SettlementRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.report.domain.TradeReport;
import com.miri.backend.report.domain.TradeReportReason;
import com.miri.backend.report.dto.TradeReportRequest;
import com.miri.backend.report.dto.TradeReportResponse;
import com.miri.backend.report.repository.TradeReportRepository;

import lombok.RequiredArgsConstructor;

/**
 * 일반 거래 신고 접수(Task 10-3, 설계 §3.3, §4-07, §6, §8.5). 양수 정산 몫이 생긴 거래의 담당자와 결제 참여자만 서로를
 * 신고한다. 신고 INSERT만 하며 정산·A8 미수령 신고·포인트·픽업 실적을 호출하거나 바꾸지 않는다.
 *
 * <p>검증 순서: 요청 규칙(400) → 모집 잠금·존재(404) → 역할별 대상 선택(400) → 모집 상태 PURCHASE_CONFIRMED·COMPLETED(409)
 * → 거래 근거(404 {@code TRADE_NOT_FOUND}) → 같은 방향 중복(409).
 *
 * <p>모집 행 잠금이 트랜잭션의 첫 DB 동작이라 같은 모집의 신고는 직렬화된다. 그래서 잠금 뒤의 중복 조회가 먼저 커밋된 같은 방향
 * 신고를 보고 409로 끝나며, 동시 요청과 네트워크 오류 뒤 재전송도 한 건만 남는다. DB의 유일 제약은 최종 방어선이다.
 */
@Service
@RequiredArgsConstructor
public class TradeReportService {

	private final TradeReportRepository tradeReportRepository;

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final SettlementRepository settlementRepository;

	private final Clock clock;

	@Transactional
	public TradeReportResponse report(Long memberId, Long recruitmentId, TradeReportRequest request) {
		TradeReportReason reason = TradeReportReason.parse(request.reason());
		String detail = TradeReport.detail(request.detail());
		Recruitment recruitment = recruitmentRepository.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		boolean host = recruitment.isHostedBy(memberId);
		// 담당자는 신고할 참여를 골라야 하고, 참여자의 상대는 담당자 한 명뿐이라 고르지 않는다.
		if (host == (request.participationId() == null)) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		Instant now = Instant.now(clock);
		RecruitmentStatus state = recruitment.statusAt(now);
		if (state != RecruitmentStatus.PURCHASE_CONFIRMED && state != RecruitmentStatus.COMPLETED) {
			throw new BusinessException(ErrorCode.TRADE_REPORT_NOT_ACTIONABLE);
		}
		Long counterpartId = host ? participantOf(recruitment, request.participationId())
				: recruitment.getHost().getId();
		Long participantId = host ? counterpartId : memberId;
		Settlement settlement = settlementRepository
				.findByPaymentRecruitmentIdAndPaymentMemberId(recruitmentId, participantId)
				.orElseThrow(() -> new BusinessException(ErrorCode.TRADE_NOT_FOUND));
		if (tradeReportRepository.existsBySettlementIdAndReporterId(settlement.getId(), memberId)) {
			throw new BusinessException(ErrorCode.TRADE_REPORT_ALREADY_EXISTS);
		}
		TradeReport report = tradeReportRepository
				.save(TradeReport.submit(settlement.getId(), memberId, counterpartId, reason, detail, now));
		return new TradeReportResponse(report.getId());
	}

	/** 담당자가 고른 참여의 회원. 이 모집의 참여가 아니거나 담당자 본인 주문이면 거래가 아니다(404). */
	private Long participantOf(Recruitment recruitment, @Nullable Long participationId) {
		Participation participation = participationRepository.findById(participationId)
				.filter(found -> found.getRecruitment().getId().equals(recruitment.getId()))
				.orElseThrow(() -> new BusinessException(ErrorCode.TRADE_NOT_FOUND));
		Long participantId = participation.getMember().getId();
		if (recruitment.isHostedBy(participantId)) {
			throw new BusinessException(ErrorCode.TRADE_NOT_FOUND);
		}
		return participantId;
	}

}
