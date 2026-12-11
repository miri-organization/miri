package com.miri.backend.receipt.comparison;

import java.util.List;
import java.util.Objects;

import com.miri.backend.receipt.analysis.ExtractedLineV1;

/**
 * 분석 줄 하나의 매칭 결과(계약서 §1 {@code analysis_line}). 생성 시 계약서의 줄 번호·출처·상태 조건을 검사한다.
 *
 * <p>{@code extracted}는 검증을 통과한 모델 원본 줄을 바꾸지 않고 보존한다(원문·정규화·온도·사이즈·옵션·이슈).
 * {@code SYSTEM} 줄은 원본이 없다. {@code quantity}는 최초 할당 가능 수량으로, {@code ITEM}의 사용 가능 수량이며
 * {@code UNASSIGNED_OPTION}·{@code UNREADABLE_REGION}·{@code SYSTEM}은 null이다.
 *
 * @param lineNo 모델 줄 1~100, 판독 누락 표시 줄 101
 * @param kind 줄 종류
 * @param source {@code MODEL} 또는 {@code SYSTEM}. {@code HOST}는 Task 8-5의 담당자 수정에서 쓴다
 * @param extracted 모델 원본 줄. {@code SYSTEM}이면 null
 * @param quantity 최초 할당 가능 수량 또는 null
 * @param matchStatus 매칭 상태. 최초 분석은 {@code EXCLUDED}를 만들지 않는다(담당자 수정 전용)
 * @param targetKey {@code MATCHED}일 때만 있는 연결 키
 * @param candidateScope 미연결 줄의 영향 범위. {@code MATCHED} 줄은 {@code NONE}
 * @param candidateKeys {@code SUBSET}일 때의 주문 조합 키(오름차순, 중복 없음). 그 밖에는 빈 목록
 */
public record AnalysisLineResult(int lineNo, ExtractedLineV1.Kind kind, Source source, ExtractedLineV1 extracted,
		Integer quantity, MatchStatus matchStatus, TargetKey targetKey, CandidateScope candidateScope,
		List<TargetKey> candidateKeys) {

	public static final int SYSTEM_LINE_NO = 101;

	public AnalysisLineResult {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(matchStatus, "matchStatus");
		Objects.requireNonNull(candidateScope, "candidateScope");
		candidateKeys = List.copyOf(candidateKeys);
		boolean system = source == Source.SYSTEM;
		if (system ? lineNo != SYSTEM_LINE_NO || extracted != null || kind != ExtractedLineV1.Kind.UNREADABLE_REGION
				: lineNo < 1 || lineNo >= SYSTEM_LINE_NO || extracted == null || extracted.kind() != kind) {
			throw new IllegalArgumentException("Invalid line number, source or extracted line");
		}
		if (system && (matchStatus != MatchStatus.UNRESOLVED || candidateScope != CandidateScope.ALL)) {
			throw new IllegalArgumentException("The system line must be unresolved and affect all orders");
		}
		// 모델 보고 수량은 ITEM에만 할당한다. 비품목 줄의 수량은 담당자가 근거를 보고 정정한 경우에만 있다(계약서 §3).
		if (quantity != null && ((kind != ExtractedLineV1.Kind.ITEM && source != Source.HOST)
				|| quantity < ExtractedLineV1.MIN_QUANTITY || quantity > ExtractedLineV1.MAX_QUANTITY)) {
			throw new IllegalArgumentException("Only ITEM or host lines may carry an assignable quantity of 1 to 999");
		}
		if ((matchStatus == MatchStatus.MATCHED) != (targetKey != null)) {
			throw new IllegalArgumentException("Only MATCHED lines carry a target key");
		}
		if (matchStatus != MatchStatus.UNRESOLVED && candidateScope != CandidateScope.NONE) {
			throw new IllegalArgumentException("Only unresolved lines have a candidate scope");
		}
		if ((candidateScope == CandidateScope.SUBSET) == candidateKeys.isEmpty()
				|| !candidateKeys.equals(candidateKeys.stream().sorted().distinct().toList())) {
			throw new IllegalArgumentException("SUBSET needs sorted distinct keys and other scopes need none");
		}
	}

	public enum Source {

		MODEL,

		HOST,

		SYSTEM

	}

	public enum MatchStatus {

		MATCHED,

		UNRESOLVED,

		EXCLUDED

	}

	/** 미연결 줄이 영향을 줄 수 있는 주문 조합의 범위. */
	public enum CandidateScope {

		/** 확실하게 주문 조합과 무관 */
		NONE,

		/** 명시적 단서가 가리키는 주문 조합만 */
		SUBSET,

		/** 범위를 좁힐 수 없어 모든 주문 조합 */
		ALL

	}

}
