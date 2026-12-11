package com.miri.backend.receipt.comparison;

import java.util.Objects;
import java.util.Set;

import org.jspecify.annotations.Nullable;

import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;

/**
 * 재비교({@link ReceiptComparator#recompare}) 입력 줄 하나(Task 8-5b, 계약서 §4 줄 수정 객체).
 *
 * <ul>
 * <li>{@code MODEL} 줄은 저장된 추출값({@code values})을 최초 비교와 같은 원문 근거 규칙으로 다시 매칭한다.
 * {@link Decision.Auto}만 허용한다.</li>
 * <li>{@code HOST} 줄은 담당자가 이미지를 보고 정정한 값이다. 원문·이슈는 보존하지만 매칭에는 담당자 값을 쓰고, 담당자
 * 수량은 확인된 수량으로 센다.</li>
 * <li>{@code SYSTEM} 줄(101번 판독 누락)은 값이 없고 항상 모든 주문 조합에 영향을 준다.</li>
 * </ul>
 *
 * @param lineNo 줄 번호
 * @param kind 최초 추출 종류. 수정으로 바뀌지 않는다
 * @param source 줄 출처
 * @param values 원문과 현재 값. {@code SYSTEM}이면 null
 * @param quantity 할당 수량. {@code MODEL}은 최초 할당 가능 수량, {@code HOST}는 담당자 수량
 * @param decision 매칭 방식
 */
public record LineEdit(int lineNo, ExtractedLineV1.Kind kind, Source source, @Nullable ExtractedLineV1 values,
		@Nullable Integer quantity, Decision decision) {

	public LineEdit {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(source, "source");
		Objects.requireNonNull(decision, "decision");
		if ((source == Source.SYSTEM) != (values == null)) {
			throw new IllegalArgumentException("Only the system line has no values");
		}
		if (source != Source.HOST && !(decision instanceof Decision.Auto)) {
			throw new IllegalArgumentException("Only host lines carry a host decision");
		}
	}

	/** 매칭 방식. */
	public sealed interface Decision {

		/** 규칙대로 다시 매칭한다. */
		record Auto() implements Decision {
		}

		/** 담당자가 고른 조합. 주문 조합이거나 현재 판매 중인 조합이어야 한다. */
		record Select(OrderCombination combination) implements Decision {

			public Select {
				Objects.requireNonNull(combination, "combination");
			}

		}

		/** 연결하지 않는다. 담당자 메뉴명의 주문 조합을 후보로 남긴다. */
		record Unresolved() implements Decision {
		}

		/** 잘못 추출된 비품목이라 최신 집계에서 뺀다. */
		record Exclude() implements Decision {
		}

		/** 이번 수정 대상이 아닌 담당자 줄. 저장된 판단을 그대로 쓴다. */
		record Keep(MatchStatus status, @Nullable OrderCombination target, CandidateScope scope,
				Set<OrderCombination> candidates) implements Decision {

			public Keep {
				Objects.requireNonNull(status, "status");
				Objects.requireNonNull(scope, "scope");
				candidates = Set.copyOf(candidates);
			}

		}

	}

}
