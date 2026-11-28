package com.miri.backend.activity.service;

import java.time.Clock;
import java.time.Instant;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.activity.domain.ActivityBucket;
import com.miri.backend.activity.domain.ActivityRelation;
import com.miri.backend.activity.dto.MyActivityResponse;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.domain.RecruitmentStatus;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;

/**
 * 내 활동 조회(공지·내 활동 정책 4장). 잠그지 않는 읽기 전용 트랜잭션 하나에서 목록, 탭별 개수, 집계를 읽는다.
 * MySQL REPEATABLE READ의 일관된 읽기는 트랜잭션의 첫 조회 시점 스냅샷을 이후 조회에도 쓰므로 목록과 개수가 어긋나지 않는다.
 * 쿼리는 최대 4개(목록, 개수, 내 주문 수량, 전달할 음료 없음)다.
 */
@Service
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class MyActivityService {

	private static final int MAX_PAGE_SIZE = 50;

	private final RecruitmentRepository recruitmentRepository;

	private final ParticipationRepository participationRepository;

	private final Clock clock;

	public MyActivityResponse list(Long memberId, String relationValue, String bucketValue, int page, int size) {
		if (page < 0 || size < 1 || size > MAX_PAGE_SIZE || (long) page * size > Integer.MAX_VALUE) {
			throw new BusinessException(ErrorCode.INVALID_INPUT);
		}
		ActivityRelation relation = ActivityRelation.from(relationValue);
		ActivityBucket bucket = ActivityBucket.from(bucketValue);
		Instant now = Instant.now(clock);
		PageRequest pageable = PageRequest.of(page, size, bucket.getSort());
		Slice<Recruitment> slice;
		List<Object[]> statusCounts;
		if (relation == ActivityRelation.HOSTED) {
			slice = recruitmentRepository.findHosted(memberId, bucket.getStatuses(), pageable);
			statusCounts = recruitmentRepository.countHostedByStatus(memberId);
		}
		else {
			slice = recruitmentRepository.findJoined(memberId, bucket.getStatuses(), pageable);
			statusCounts = recruitmentRepository.countJoinedByStatus(memberId);
		}
		List<Long> ids = slice.getContent().stream().map(Recruitment::getId).toList();
		Map<Long, Integer> myQuantities = ids.isEmpty() ? Map.of()
				: toIntMap(participationRepository.sumMyQuantities(memberId, ids));
		// 확정 전의 구매 결과가 간접적으로 드러나지 않도록 확정·완료 모집에서만 계산한다(H13 보완).
		List<Long> confirmedIds = slice.getContent().stream().filter(Recruitment::isPurchaseConfirmed)
				.map(Recruitment::getId).toList();
		Map<Long, Boolean> nothingToDeliver = new HashMap<>();
		if (!confirmedIds.isEmpty()) {
			Map<Long, Integer> delivered = toIntMap(participationRepository.sumActualQuantitiesOfOthers(confirmedIds));
			confirmedIds.forEach(id -> nothingToDeliver.put(id, delivered.getOrDefault(id, 0) == 0));
		}
		return MyActivityResponse.of(relation, bucket, slice, MyActivityResponse.Counts.of(toStatusMap(statusCounts)),
				myQuantities, nothingToDeliver, now);
	}

	private static Map<Long, Integer> toIntMap(List<Object[]> rows) {
		Map<Long, Integer> map = new HashMap<>();
		rows.forEach(row -> map.put((Long) row[0], ((Number) row[1]).intValue()));
		return map;
	}

	private static Map<RecruitmentStatus, Long> toStatusMap(List<Object[]> rows) {
		Map<RecruitmentStatus, Long> map = new EnumMap<>(RecruitmentStatus.class);
		rows.forEach(row -> map.put((RecruitmentStatus) row[0], ((Number) row[1]).longValue()));
		return map;
	}

}
