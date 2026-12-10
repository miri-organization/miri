package com.miri.backend.activity.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.activity.dto.PickupStatsResponse;
import com.miri.backend.activity.repository.PickupStatsRepository;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 픽업 실적 조회(Task 10-2, 설계 §3.2·§8.5). 기간 제한 없는 누적 건수이며 DB에 쓰지 않는다. 두 건수는 같은 읽기 트랜잭션의
 * 스냅샷에서 센다.
 */
@Service
@RequiredArgsConstructor
public class PickupStatsService {

	private final PickupStatsRepository pickupStatsRepository;

	private final RecruitmentRepository recruitmentRepository;

	@Transactional(readOnly = true)
	public PickupStatsResponse getMine(Long memberId) {
		return stats(memberId);
	}

	/**
	 * 모집 담당자의 픽업 실적. 모집 상세를 볼 수 있는 로그인 회원이면 누구나 조회한다. 상세는 존재하는 모든 모집을 공개하므로 모집이
	 * 없을 때만 404 {@code RECRUITMENT_NOT_FOUND}다. 담당자 회원 ID나 닉네임은 응답에 넣지 않는다(상세가 이미 보여 준다).
	 */
	@Transactional(readOnly = true)
	public PickupStatsResponse getHost(Long recruitmentId) {
		Recruitment recruitment = recruitmentRepository.findById(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		return stats(recruitment.getHost().getId());
	}

	private PickupStatsResponse stats(Long memberId) {
		return new PickupStatsResponse(pickupStatsRepository.countProvided(memberId),
				pickupStatsRepository.countReceived(memberId));
	}

}
