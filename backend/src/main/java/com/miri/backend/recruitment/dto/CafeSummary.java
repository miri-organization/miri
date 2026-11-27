package com.miri.backend.recruitment.dto;

import com.miri.backend.cafe.domain.Cafe;

/**
 * active는 카페의 판매 여부다. 모집 참여 가능 여부 전체를 뜻하지 않는다(R13). 상태와 정원은 따로 판단한다.
 */
public record CafeSummary(Long cafeId, String name, boolean active) {

	static CafeSummary from(Cafe cafe) {
		return new CafeSummary(cafe.getId(), cafe.getName(), cafe.isActive());
	}

}
