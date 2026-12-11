package com.miri.backend.receipt.service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.miri.backend.receipt.comparison.AnalysisLineResult.CandidateScope;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.ComparisonItem;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Item;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Line;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 검토 대상·증거·검토 JSON 규칙(Task 8-5b, 계약서 §4 검토 대상·해결 객체).
 *
 * <ul>
 * <li>검토 대상은 미연결 줄과 {@code MISMATCH}·{@code UNKNOWN} 비교 항목이다. 미연결 줄은 그 자체로 확인 불가 대상이다.</li>
 * <li>비교 항목의 증거는 항목 값(조합·수량·판정)과 기여 줄(연결 줄, 그 항목을 후보로 가진 미연결 줄, 모든 주문에 영향을 주는
 * 줄)이다. 추가 조합은 미연결 줄 전체가 기여한다. 재비교 뒤 증거가 같은 대상만 이전 검토를 유지한다.</li>
 * <li>줄의 증거는 그 줄의 저장 값 전체다.</li>
 * </ul>
 */
final class ReceiptReviewRules {

	static final int MAX_NOTE_LENGTH = 500;

	static final String NOTE = "NOTE";

	static final String GROUP_NOTE = "GROUP_NOTE";

	static final String SHORTAGE = "SHORTAGE";

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private ReceiptReviewRules() {
	}

	static boolean reviewable(Item item) {
		return item.result() != ComparisonItem.Result.MATCH;
	}

	static boolean reviewable(Line line) {
		return line.matchStatus() == MatchStatus.UNRESOLVED;
	}

	/** 공통 설명을 붙일 수 있는 확인 불가 비교 항목. */
	static boolean unknown(Item item) {
		return item.result() == ComparisonItem.Result.UNKNOWN;
	}

	/** 부족분 설명을 붙일 수 있는 항목: 주문 조합의 확정 수량이 주문 수량보다 적은 불일치. */
	static boolean hasShortage(Item item) {
		return item.kind() == ComparisonItem.Kind.ORDERED && item.result() == ComparisonItem.Result.MISMATCH
				&& item.receiptQuantity() != null && item.receiptQuantity() < item.orderedQuantity();
	}

	static long shortage(Item item) {
		return item.orderedQuantity() - item.receiptQuantity();
	}

	/** 비교 항목별 증거. 키는 연결 키다. */
	static Map<String, List<Object>> itemEvidence(List<Line> lines, List<Item> items) {
		List<Line> bareLines = lines.stream().map(ReceiptReviewRules::bare)
				.sorted(Comparator.comparingInt(Line::lineNo)).toList();
		Map<String, List<Object>> evidence = new HashMap<>();
		for (Item item : items) {
			List<Line> contributors = bareLines.stream().filter(line -> contributes(line, item)).toList();
			evidence.put(item.targetKey(), List.of(bare(item), contributors));
		}
		return evidence;
	}

	private static boolean contributes(Line line, Item item) {
		return switch (line.matchStatus()) {
			case MATCHED -> item.targetKey().equals(line.targetKey());
			case UNRESOLVED -> item.kind() == ComparisonItem.Kind.EXTRA || line.candidateScope() == CandidateScope.ALL
					|| line.candidateKeys().contains(item.targetKey());
			case EXCLUDED -> false;
		};
	}

	static Line bare(Line line) {
		return new Line(line.lineNo(), line.kind(), line.source(), line.rawText(), line.rawItemName(),
				line.normalizedMenuName(), line.temperature(), line.sizeLabel(), line.options(), line.quantity(),
				line.issues(), line.matchStatus(), line.targetKey(), line.candidateScope(), line.candidateKeys(), null,
				null);
	}

	static Item bare(Item item) {
		return new Item(item.targetKey(), item.kind(), item.menuId(), item.optionIds(), item.menuName(),
				item.optionLabels(), item.orderedQuantity(), item.knownQuantity(), item.receiptQuantity(), item.result(),
				null, null);
	}

	static JsonNode note(String note) {
		return normalized(JSON.createObjectNode().put("type", NOTE).put("note", note));
	}

	static JsonNode groupNote(String note, UUID groupId) {
		return normalized(
				JSON.createObjectNode().put("type", GROUP_NOTE).put("note", note).put("groupId", groupId.toString()));
	}

	/**
	 * 부족분 설명. {@code items}는 고른 품목의 미구매 근거, {@code targets}는 같은 조합 구매 대상 전체의 주문·실제 수량이다. 둘
	 * 다 주문 품목 ID 순이며 확정 때 같은 방법으로 다시 만들어 비교한다.
	 */
	static JsonNode shortage(long shortageQuantity, List<ShortageEvidence> rows, List<TargetEvidence> targets) {
		ObjectNode review = JSON.createObjectNode().put("type", SHORTAGE).put("shortageQuantity", shortageQuantity);
		var ids = review.putArray("orderItemIds");
		var items = review.putArray("items");
		for (ShortageEvidence row : rows) {
			ids.add(row.orderItemId());
			items.addObject().put("orderItemId", row.orderItemId()).put("orderedQuantity", row.orderedQuantity())
					.put("actualQuantity", row.actualQuantity()).put("shortageReason", row.shortageReason());
		}
		var all = review.putArray("targets");
		for (TargetEvidence target : targets) {
			all.addObject().put("orderItemId", target.orderItemId()).put("orderedQuantity", target.orderedQuantity())
					.put("actualQuantity", target.actualQuantity());
		}
		return normalized(review);
	}

	/**
	 * 저장 후 다시 읽은 검토와 같은 노드 형태로 맞춘다. 직접 만든 노드는 정수를 long으로 담지만 저장된 JSON을 읽으면 작은
	 * 정수는 int 노드라서, 같은 내용이어도 노드 비교가 달라진다.
	 */
	private static JsonNode normalized(JsonNode review) {
		return JSON.readTree(JSON.writeValueAsString(review));
	}

	static String type(JsonNode review) {
		return review.path("type").asString();
	}

	static List<Long> orderItemIds(JsonNode review) {
		return review.path("orderItemIds").valueStream().map(JsonNode::asLong).toList();
	}

	/** 같은 조합 구매 대상 하나의 주문·실제 수량. */
	record TargetEvidence(long orderItemId, int orderedQuantity, int actualQuantity) {
	}

	/** 부족분 설명에 쓴 주문 품목 하나의 근거. */
	record ShortageEvidence(long orderItemId, int orderedQuantity, int actualQuantity, String shortageReason) {
	}

}
