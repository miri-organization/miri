package com.miri.backend.receipt.analysis;

/**
 * 공급자 독립 영수증 분석 계약(Task 8-2 계약서 §3).
 *
 * <p>동기 함수다. 호출 스레드, 대기, 재시도 관리는 Task 8-6의 Worker가 맡는다. 구현체는 공급자 SDK의 예외나
 * 메시지를 밖으로 내보내지 않고 {@link AnalysisOutcome.Failure}의 내부 실패 코드로 정규화한다. 응답 본문은
 * 검증하지 않은 채 {@link AnalysisOutcome.Success}로 돌려주고, 검증은 {@link ReceiptExtractionValidator}가 한다.
 */
public interface ReceiptImageAnalyzer {

	AnalysisOutcome analyze(ReceiptImageInput input);

}
