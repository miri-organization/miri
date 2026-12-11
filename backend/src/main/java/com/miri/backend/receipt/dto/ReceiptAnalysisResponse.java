package com.miri.backend.receipt.dto;

import java.time.Instant;
import java.util.List;

import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult;
import com.miri.backend.receipt.comparison.ComparisonItem;
import com.miri.backend.receipt.comparison.OptionLabel;
import com.miri.backend.receipt.domain.ReceiptAnalysis;

import io.swagger.v3.oas.annotations.media.Schema;
import tools.jackson.databind.JsonNode;

/**
 * 분석 상세 DTO(계약서 §4). 유효한 성공본만 {@code result}를 가진다. 같은 모집의 이전 리비전·대체된 성공본·진행 중이거나 실패한
 * 시도는 상태만 반환하고 {@code effective=false}, {@code result=null}이다. 공급자 정보, 저장 키, 회원 정보는 담지 않는다.
 */
public record ReceiptAnalysisResponse(long analysisId, long receiptRevision, ReceiptAnalysis.Status status,
		boolean effective, AnalysisFailureCode failureCode, ReceiptAnalysis.InvalidationCode invalidationCode,
		Instant requestedAt, Instant startedAt, Instant finishedAt, Result result) {

	/** 유효한 성공본의 최초본({@code INITIAL})과 최신본({@code CURRENT}). */
	@Schema(name = "ReceiptAnalysisResponseResult")
	public record Result(ReceiptExtractionV1.Coverage coverage, long comparisonVersion, long editVersion,
			Snapshot initial, Snapshot current) {
	}

	/** 줄은 줄 번호 순, 비교 항목은 주문 조합 다음 추가 조합이며 각각 연결 키 순이다. */
	@Schema(name = "ReceiptAnalysisResponseSnapshot")
	public record Snapshot(List<Line> lines, List<Item> comparisonItems) {
	}

	/**
	 * 분석 줄. 원문·정규화·옵션·이슈는 모델이 보고한 값 그대로이고, {@code quantity}는 최초 할당 가능 수량이다. 연결 키와 후보
	 * 키는 소문자 16진수 64자다. 검토({@code review})는 Task 8-5b에서 채운다.
	 */
	@Schema(name = "ReceiptAnalysisResponseLine")
	public record Line(int lineNo, ExtractedLineV1.Kind kind, AnalysisLineResult.Source source, String rawText,
			String rawItemName, String normalizedMenuName, ExtractedLineV1.Temperature temperature, String sizeLabel,
			List<String> options, Integer quantity, List<ExtractedLineV1.Issue> issues,
			AnalysisLineResult.MatchStatus matchStatus, String targetKey, AnalysisLineResult.CandidateScope candidateScope,
			List<String> candidateKeys, JsonNode review, Instant reviewedAt) {
	}

	@Schema(name = "ReceiptAnalysisResponseItem")
	public record Item(String targetKey, ComparisonItem.Kind kind, long menuId, List<Long> optionIds, String menuName,
			List<OptionLabel> optionLabels, long orderedQuantity, long knownQuantity, Long receiptQuantity,
			ComparisonItem.Result result, JsonNode review, Instant reviewedAt) {
	}

}
