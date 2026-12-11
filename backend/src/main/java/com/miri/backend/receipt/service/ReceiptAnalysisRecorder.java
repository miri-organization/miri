package com.miri.backend.receipt.service;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.analysis.ReceiptExtractionValidator;
import com.miri.backend.receipt.service.ReceiptAnalysisTransactions.Recording;

import lombok.RequiredArgsConstructor;

/**
 * 분석기 결과를 분석 시도에 반영하는 진입점. Task 8-6의 Worker가 {@code ReceiptImageAnalyzer} 호출 뒤 이 메서드를 부른다.
 *
 * <p>응답 본문의 구조·의미 검증은 트랜잭션 밖에서 기존 {@link ReceiptExtractionValidator}로 하고(계약서 §5 "외부 분석"), DB 반영만
 * {@link ReceiptAnalysisTransactions}의 짧은 잠금 트랜잭션에서 한다. 검증 실패는 검증기가 정한 실패 코드
 * ({@code INVALID_RESPONSE}, {@code IMAGE_UNREADABLE})로 기록한다. 결과에 담긴 전송 증거는 같은 선점 토큰의 외부 작업 회계에만
 * 반영한다. 선점과 전송 예약은 Worker가 한다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisRecorder {

	private final ReceiptAnalysisTransactions transactions;

	public Recording complete(long analysisId, UUID claimToken, AnalysisOutcome outcome) {
		long recruitmentId = transactions.recruitmentIdOf(analysisId);
		return switch (outcome) {
			case AnalysisOutcome.Failure failure ->
				transactions.applyFailure(recruitmentId, analysisId, claimToken, failure.deliveryEvidence(),
						failure.failureCode());
			case AnalysisOutcome.Success success -> switch (ReceiptExtractionValidator.validate(success.jsonUtf8())) {
				case ExtractionValidationResult.Valid valid ->
					transactions.applySuccess(recruitmentId, analysisId, claimToken,
						success.deliveryEvidence(), valid);
				case ExtractionValidationResult.Invalid invalid ->
					transactions.applyFailure(recruitmentId, analysisId, claimToken,
						success.deliveryEvidence(), invalid.failureCode());
			};
		};
	}

}
