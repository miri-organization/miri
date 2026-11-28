package com.miri.backend.participation.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.dto.HostOrdersResponse;
import com.miri.backend.participation.dto.MyOrderResponse;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 주문 조회. 잠그지 않으며 모집 상태와 관계없이 조회할 수 있다(권한표 8·9장). 응답은 주문 시점 스냅샷이다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class ParticipationQueryService {

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	/**
	 * 담당자 본인 주문도 이 API로 본다. 참여하지 않았으면 404(P8). 구매 확정 이후에는 본인의 구매 결과와 금액을 함께 준다
	 * (구매 정책 8.3). 모집은 상태를 보기 위해 읽으며 쿼리 수는 존재 확인과 같다.
	 */
	public MyOrderResponse getMyOrder(Long memberId, Long recruitmentId) {
		Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		Participation participation = participationRepository.findWithItems(recruitmentId, memberId)
				.orElseThrow(() -> new BusinessException(ErrorCode.PARTICIPATION_NOT_FOUND));
		return MyOrderResponse.of(recruitment, participation);
	}

	/** 담당자만 본다. 다른 참여자의 주문은 담당자 외에게 공개하지 않는다(권한표 5장). */
	public HostOrdersResponse getHostOrders(Long memberId, Long recruitmentId) {
		Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		if (!recruitment.isHostedBy(memberId)) {
			throw new BusinessException(ErrorCode.ACCESS_DENIED);
		}
		return HostOrdersResponse.of(recruitment, participationRepository.findAllWithMemberAndItems(recruitmentId));
	}

}
