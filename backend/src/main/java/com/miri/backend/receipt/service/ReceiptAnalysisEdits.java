package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.domain.OrderCombination;
import com.miri.backend.participation.domain.OrderItem;
import com.miri.backend.participation.domain.Participation;
import com.miri.backend.participation.repository.ParticipationRepository;
import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.ComparisonInput;
import com.miri.backend.receipt.comparison.LineEdit;
import com.miri.backend.receipt.comparison.OrderedItem;
import com.miri.backend.receipt.comparison.ReceiptComparator;
import com.miri.backend.receipt.comparison.ReceiptComparison;
import com.miri.backend.receipt.comparison.TargetKey;
import com.miri.backend.receipt.domain.Receipt;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptImage;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Item;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Line;
import com.miri.backend.receipt.dto.ReceiptLinesRequest;
import com.miri.backend.receipt.dto.ReceiptReviewRequest;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.AnalysisDetailStore.Review;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.repository.ReceiptImageRepository;
import com.miri.backend.receipt.repository.ReceiptRepository;
import com.miri.backend.recruitment.domain.AnalysisUsage;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

import lombok.RequiredArgsConstructor;
import tools.jackson.databind.JsonNode;

/**
 * 분석 최신본의 담당자 수정·검토와 AI 활용 확정 조건(Task 8-5b, 계약서 §4).
 *
 * <p>수정과 검토는 모집 잠금 아래에서 현재 리비전, 최신 유효 성공본, 같은 리비전의 재분석 여부, 편집 버전을 확인한 뒤 한
 * 트랜잭션으로 반영한다. 수정은 최신본을 다시 비교해 통째로 다시 쓰고(비교·편집 버전 증가), 증거가 바뀐 대상의 검토만
 * 해제한다. 검토는 대상 행의 검토만 바꾼다(편집 버전 증가). 값이 같으면 버전을 올리지 않는다. 최초본({@code INITIAL})은
 * 바꾸지 않는다.
 *
 * <p>분석 결과는 실제 구매 수량을 쓰지 않는다. 부족분 검토는 기존 구매 API로 기록한 실제 수량·미구매 사유를 근거로 저장하고
 * 확정 때 다시 확인한다. AI 결과로 자동 확정하지 않는다.
 */
@Service
@RequiredArgsConstructor
public class ReceiptAnalysisEdits {

	private static final int MAX_LINE_NO = 101;

	private final RecruitmentRepository recruitments;

	private final ReceiptRepository receipts;

	private final ReceiptImageRepository images;

	private final ReceiptAnalysisRepository analyses;

	private final AnalysisDetailStore details;

	private final ReceiptAnalysisQueries queries;

	private final ComparisonInputAssembler assembler;

	private final ParticipationRepository participations;

	private final Clock clock;

	// 줄 수정

	@Transactional
	public ReceiptAnalysisResponse editLines(long memberId, long recruitmentId, long analysisId,
			ReceiptLinesRequest request) {
		Map<Integer, Change> changes = changes(request);
		Instant now = now();
		Editable editable = editable(memberId, recruitmentId, analysisId, revision(request.receiptRevision()),
				version(request.expectedEditVersion()), now);
		ReceiptAnalysisResponse.Snapshot current = details.read(analysisId, SnapshotSlot.CURRENT);
		Map<Integer, Line> storedLines = current.lines().stream()
				.collect(Collectors.toMap(Line::lineNo, Function.identity()));
		Map<String, Item> storedItems = current.comparisonItems().stream()
				.collect(Collectors.toMap(Item::targetKey, Function.identity()));
		for (Change change : changes.values()) {
			Line stored = storedLines.get(change.lineNo());
			// 전체 판독 누락을 뜻하는 SYSTEM 줄은 검토만 할 수 있다.
			if (stored == null || stored.source() == Source.SYSTEM) {
				throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
			}
		}
		List<LineEdit> edits = current.lines().stream().map(stored -> {
			Change change = changes.get(stored.lineNo());
			return change == null ? kept(stored, storedItems) : edited(stored, change);
		}).toList();
		ComparisonInput input = assembler.assemble(editable.recruitment(), editable.analysis());
		ReceiptComparison next;
		try {
			next = ReceiptComparator.recompare(editable.analysis().getCoverage(), edits, input);
		} catch (ReceiptComparator.InvalidLineEditException invalid) {
			throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
		}
		List<Line> nextLines = next.lines().stream().map(AnalysisDetailStore::view).toList();
		List<Item> nextItems = next.items().stream().map(AnalysisDetailStore::view).toList();
		List<Line> bareLines = current.lines().stream().map(ReceiptReviewRules::bare).toList();
		List<Item> bareItems = current.comparisonItems().stream().map(ReceiptReviewRules::bare).toList();
		if (nextLines.equals(bareLines) && nextItems.equals(bareItems)) {
			return queries.detail(memberId, recruitmentId, analysisId);
		}
		Map<String, List<Object>> before = ReceiptReviewRules.itemEvidence(current.lines(), current.comparisonItems());
		Map<String, List<Object>> after = ReceiptReviewRules.itemEvidence(nextLines, nextItems);
		Map<TargetKey, Review> itemReviews = new HashMap<>();
		for (Item item : nextItems) {
			Item old = storedItems.get(item.targetKey());
			if (old != null && old.review() != null && ReceiptReviewRules.reviewable(item)
					&& before.get(item.targetKey()).equals(after.get(item.targetKey()))) {
				itemReviews.put(new TargetKey(item.targetKey()), new Review(old.review(), old.reviewedAt()));
			}
		}
		Map<Integer, Review> lineReviews = new HashMap<>();
		for (Line line : nextLines) {
			Line old = storedLines.get(line.lineNo());
			if (old != null && old.review() != null && ReceiptReviewRules.reviewable(line)
					&& ReceiptReviewRules.bare(old).equals(line)) {
				lineReviews.put(line.lineNo(), new Review(old.review(), old.reviewedAt()));
			}
		}
		details.replaceCurrent(analysisId, next, lineReviews, itemReviews);
		editable.analysis().recompared();
		return queries.detail(memberId, recruitmentId, analysisId);
	}

	/** 수정 대상이 아닌 줄. 모델 줄은 같은 규칙으로 재현하고, 담당자 줄은 저장된 판단을 쓴다. */
	private static LineEdit kept(Line stored, Map<String, Item> storedItems) {
		return switch (stored.source()) {
			case SYSTEM -> new LineEdit(stored.lineNo(), stored.kind(), Source.SYSTEM, null, null,
					new LineEdit.Decision.Auto());
			case MODEL -> new LineEdit(stored.lineNo(), stored.kind(), Source.MODEL, storedValues(stored),
					stored.quantity(), new LineEdit.Decision.Auto());
			case HOST -> {
				OrderCombination target = stored.targetKey() == null ? null
						: combination(storedItems.get(stored.targetKey()));
				Set<OrderCombination> candidates = new HashSet<>();
				stored.candidateKeys().forEach(key -> candidates.add(combination(storedItems.get(key))));
				yield new LineEdit(stored.lineNo(), stored.kind(), Source.HOST, storedValues(stored), stored.quantity(),
						new LineEdit.Decision.Keep(stored.matchStatus(), target, stored.candidateScope(), candidates));
			}
		};
	}

	/** 요청한 줄. 값과 자동 매칭이 그대로인 모델 줄은 모델 줄로 남고, 그 밖에는 담당자 줄이 된다. */
	private static LineEdit edited(Line stored, Change change) {
		ExtractedLineV1 values = new ExtractedLineV1(stored.kind(), stored.rawText(), stored.rawItemName(),
				change.normalizedMenuName(), change.temperature(), change.sizeLabel(), change.options(),
				change.quantity(), stored.issues());
		boolean sameValues = Objects.equals(change.normalizedMenuName(), stored.normalizedMenuName())
				&& change.temperature() == stored.temperature()
				&& Objects.equals(change.sizeLabel(), stored.sizeLabel())
				&& Objects.equals(change.options(), stored.options())
				&& Objects.equals(change.quantity(), stored.quantity());
		if (sameValues && stored.source() == Source.MODEL && change.decision() instanceof LineEdit.Decision.Auto) {
			return new LineEdit(stored.lineNo(), stored.kind(), Source.MODEL, values, stored.quantity(),
					change.decision());
		}
		return new LineEdit(stored.lineNo(), stored.kind(), Source.HOST, values, change.quantity(), change.decision());
	}

	private static ExtractedLineV1 storedValues(Line stored) {
		return new ExtractedLineV1(stored.kind(), stored.rawText(), stored.rawItemName(), stored.normalizedMenuName(),
				stored.temperature(), stored.sizeLabel(), stored.options(), stored.quantity(), stored.issues());
	}

	private static OrderCombination combination(Item item) {
		if (item == null) {
			throw new IllegalStateException("A stored line refers to a missing comparison item");
		}
		return OrderCombination.of(item.menuId(), item.optionIds());
	}

	/** 형식 검사. 줄 번호 중복·범위, 텍스트 길이, 옵션 개수, 수량 범위, 조합 형식 위반은 400 {@code INVALID_INPUT}이다. */
	private static Map<Integer, Change> changes(ReceiptLinesRequest request) {
		List<ReceiptLinesRequest.LineChange> lines = request.lines();
		if (lines == null || lines.isEmpty() || lines.size() > MAX_LINE_NO) {
			throw invalidInput();
		}
		Map<Integer, Change> changes = new LinkedHashMap<>();
		for (ReceiptLinesRequest.LineChange line : lines) {
			if (line == null || line.lineNo() == null || line.lineNo() < 1 || line.lineNo() > MAX_LINE_NO
					|| line.match() == null) {
				throw invalidInput();
			}
			Change change = new Change(line.lineNo(), text(line.normalizedMenuName()), line.temperature(),
					text(line.sizeLabel()), options(line.options()), quantity(line.quantity()), decision(line.match()));
			if (changes.putIfAbsent(change.lineNo(), change) != null) {
				throw invalidInput();
			}
		}
		return changes;
	}

	private static @Nullable String text(@Nullable String value) {
		if (value == null) {
			return null;
		}
		String stripped = value.strip();
		if (stripped.isEmpty() || stripped.length() > ExtractedLineV1.MAX_TEXT_LENGTH) {
			throw invalidInput();
		}
		return stripped;
	}

	private static @Nullable List<String> options(@Nullable List<String> values) {
		if (values == null) {
			return null;
		}
		if (values.size() > ExtractedLineV1.MAX_OPTIONS) {
			throw invalidInput();
		}
		List<String> options = new ArrayList<>();
		for (String value : values) {
			String stripped = value == null ? "" : value.strip();
			if (stripped.isEmpty() || stripped.length() > ExtractedLineV1.MAX_OPTION_LENGTH) {
				throw invalidInput();
			}
			options.add(stripped);
		}
		return List.copyOf(options);
	}

	private static @Nullable Integer quantity(@Nullable Integer value) {
		if (value != null && (value < ExtractedLineV1.MIN_QUANTITY || value > ExtractedLineV1.MAX_QUANTITY)) {
			throw invalidInput();
		}
		return value;
	}

	private static LineEdit.Decision decision(ReceiptLinesRequest.Match match) {
		return switch (match) {
			case ReceiptLinesRequest.Match.Auto auto -> new LineEdit.Decision.Auto();
			case ReceiptLinesRequest.Match.Unresolved unresolved -> new LineEdit.Decision.Unresolved();
			case ReceiptLinesRequest.Match.Exclude exclude -> new LineEdit.Decision.Exclude();
			case ReceiptLinesRequest.Match.Select select -> {
				if (select.menuId() == null || select.menuId() < 1 || select.optionIds() == null
						|| select.optionIds().size() > ExtractedLineV1.MAX_OPTIONS) {
					throw invalidInput();
				}
				Set<Long> distinct = new HashSet<>();
				for (Long optionId : select.optionIds()) {
					if (optionId == null || optionId < 1 || !distinct.add(optionId)) {
						throw invalidInput();
					}
				}
				yield new LineEdit.Decision.Select(OrderCombination.of(select.menuId(), distinct));
			}
		};
	}

	// 검토

	@Transactional
	public ReceiptAnalysisResponse review(long memberId, long recruitmentId, long analysisId,
			ReceiptReviewRequest request) {
		List<ReviewTarget> targets = targets(request.targets());
		ReceiptReviewRequest.Resolution resolution = request.resolution();
		String note = resolutionShape(resolution, targets.size());
		Instant now = now();
		Editable editable = editable(memberId, recruitmentId, analysisId, revision(request.receiptRevision()),
				version(request.expectedEditVersion()), now);
		ReceiptAnalysisResponse.Snapshot current = details.read(analysisId, SnapshotSlot.CURRENT);
		Map<Integer, Line> lines = current.lines().stream().collect(Collectors.toMap(Line::lineNo, Function.identity()));
		Map<String, Item> items = current.comparisonItems().stream()
				.collect(Collectors.toMap(Item::targetKey, Function.identity()));
		List<JsonNode> existing = new ArrayList<>();
		for (ReviewTarget target : targets) {
			existing.add(target.lineNo() != null ? reviewableLine(lines, target.lineNo()).review()
					: reviewableItem(items, target.targetKey()).review());
		}
		JsonNode next = switch (resolution) {
			case null -> null;
			case ReceiptReviewRequest.Resolution.Note ignored -> ReceiptReviewRules.note(note);
			case ReceiptReviewRequest.Resolution.GroupNote ignored -> {
				// 공통 설명은 확인 불가 대상에만 붙인다. 미연결 줄은 그 자체로 확인 불가 대상이다.
				for (ReviewTarget target : targets) {
					if (target.targetKey() != null && !ReceiptReviewRules.unknown(items.get(target.targetKey()))) {
						throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
					}
				}
				yield ReceiptReviewRules.groupNote(note, UUID.randomUUID());
			}
			case ReceiptReviewRequest.Resolution.Shortage shortage -> {
				ReviewTarget target = targets.getFirst();
				if (target.targetKey() == null || !ReceiptReviewRules.hasShortage(items.get(target.targetKey()))) {
					throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
				}
				yield shortageReview(editable.recruitment(), items.get(target.targetKey()), shortage.orderItemIds())
						.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET));
			}
		};
		boolean changed = false;
		for (int i = 0; i < targets.size(); i++) {
			if (Objects.equals(existing.get(i), next)) {
				continue;
			}
			changed = true;
			Review review = next == null ? null : new Review(next, now);
			ReviewTarget target = targets.get(i);
			if (target.lineNo() != null) {
				details.setLineReview(analysisId, target.lineNo(), review);
			} else {
				details.setItemReview(analysisId, new TargetKey(target.targetKey()), review);
			}
		}
		if (changed) {
			editable.analysis().reviewed();
		}
		return queries.detail(memberId, recruitmentId, analysisId);
	}

	private static Line reviewableLine(Map<Integer, Line> lines, int lineNo) {
		Line line = lines.get(lineNo);
		if (line == null || !ReceiptReviewRules.reviewable(line)) {
			throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
		}
		return line;
	}

	private static Item reviewableItem(Map<String, Item> items, String targetKey) {
		Item item = items.get(targetKey);
		if (item == null || !ReceiptReviewRules.reviewable(item)) {
			throw new BusinessException(ErrorCode.INVALID_RECEIPT_TARGET);
		}
		return item;
	}

	private static List<ReviewTarget> targets(List<ReceiptReviewRequest.Target> requested) {
		if (requested == null || requested.isEmpty() || requested.size() > 2 * MAX_LINE_NO) {
			throw invalidInput();
		}
		Set<ReviewTarget> seen = new HashSet<>();
		List<ReviewTarget> targets = new ArrayList<>();
		for (ReceiptReviewRequest.Target target : requested) {
			ReviewTarget resolved = switch (target) {
				case null -> throw invalidInput();
				case ReceiptReviewRequest.Target.Line line -> {
					if (line.lineNo() == null || line.lineNo() < 1 || line.lineNo() > MAX_LINE_NO) {
						throw invalidInput();
					}
					yield new ReviewTarget(line.lineNo(), null);
				}
				case ReceiptReviewRequest.Target.Comparison comparison -> {
					if (comparison.targetKey() == null || !comparison.targetKey().matches("[0-9a-f]{64}")) {
						throw invalidInput();
					}
					yield new ReviewTarget(null, comparison.targetKey());
				}
			};
			if (!seen.add(resolved)) {
				throw invalidInput();
			}
			targets.add(resolved);
		}
		return targets;
	}

	/** 해결 객체의 형식. 메모 하나·부족분은 대상 1개, 공통 설명은 2개 이상이다. 메모를 정리해 돌려준다. */
	private static @Nullable String resolutionShape(ReceiptReviewRequest.@Nullable Resolution resolution,
			int targetCount) {
		return switch (resolution) {
			case null -> null;
			case ReceiptReviewRequest.Resolution.Note note -> {
				if (targetCount != 1) {
					throw invalidInput();
				}
				yield noteText(note.note());
			}
			case ReceiptReviewRequest.Resolution.GroupNote group -> {
				if (targetCount < 2) {
					throw invalidInput();
				}
				yield noteText(group.note());
			}
			case ReceiptReviewRequest.Resolution.Shortage shortage -> {
				List<Long> ids = shortage.orderItemIds();
				if (targetCount != 1 || ids == null || ids.isEmpty()
						|| ids.stream().anyMatch(id -> id == null || id < 1)
						|| ids.stream().distinct().count() != ids.size()) {
					throw invalidInput();
				}
				yield null;
			}
		};
	}

	private static String noteText(@Nullable String note) {
		String stripped = note == null ? "" : note.strip();
		if (stripped.isEmpty() || stripped.length() > ReceiptReviewRules.MAX_NOTE_LENGTH) {
			throw invalidInput();
		}
		return stripped;
	}

	/**
	 * 확정 부족분(주문 수량 - 영수증 확정 수량)을 같은 모집·조합의 구매 대상 주문 품목의 미구매 수량 합으로 정확히 설명하면 검토
	 * JSON을 만든다. 고른 품목은 각각 실제 구매 수량이 주문보다 적고 미구매 사유가 있어야 한다.
	 *
	 * <p>고른 품목만이 아니라 <b>같은 조합의 구매 대상 전체</b>를 본다. 모두 실제 구매 수량이 기록되어 있어야 하고, 전체의
	 * 미구매 수량 합도 부족분과 같아야 한다(고르지 않은 품목은 주문대로 샀어야 한다). 전체의 주문·실제 수량을 검토 JSON의
	 * {@code targets}에 남기므로, 검토 뒤 다른 참여자의 실제 구매 수량이 바뀌면 확정 때 다시 만든 JSON이 달라져 재검토를
	 * 요구한다.
	 */
	private java.util.Optional<JsonNode> shortageReview(Recruitment recruitment, Item item, List<Long> orderItemIds) {
		OrderCombination combination = combination(item);
		List<Long> sameCombination = assembler.assemble(recruitment).orderedItems().stream()
				.filter(target -> target.combination().equals(combination)).map(OrderedItem::orderItemId).sorted()
				.toList();
		Map<Long, OrderItem> orderItems = participations.findAllWithMemberAndItems(recruitment.getId()).stream()
				.map(Participation::getItems).flatMap(List::stream)
				.collect(Collectors.toMap(OrderItem::getId, Function.identity()));
		long shortage = ReceiptReviewRules.shortage(item);
		List<ReceiptReviewRules.TargetEvidence> targets = new ArrayList<>();
		long missing = 0;
		for (Long id : sameCombination) {
			OrderItem orderItem = orderItems.get(id);
			if (orderItem == null || orderItem.getActualQuantity() == null) {
				return java.util.Optional.empty();
			}
			missing += orderItem.getQuantity() - orderItem.getActualQuantity();
			targets.add(new ReceiptReviewRules.TargetEvidence(id, orderItem.getQuantity(),
					orderItem.getActualQuantity()));
		}
		if (missing != shortage) {
			return java.util.Optional.empty();
		}
		List<ReceiptReviewRules.ShortageEvidence> rows = new ArrayList<>();
		long explained = 0;
		for (Long id : orderItemIds.stream().sorted().toList()) {
			OrderItem orderItem = orderItems.get(id);
			if (!sameCombination.contains(id) || orderItem == null) {
				return java.util.Optional.empty();
			}
			int actual = orderItem.getActualQuantity();
			String reason = orderItem.getShortageReason();
			if (actual >= orderItem.getQuantity() || reason == null) {
				return java.util.Optional.empty();
			}
			explained += orderItem.getQuantity() - actual;
			rows.add(new ReceiptReviewRules.ShortageEvidence(id, orderItem.getQuantity(), actual, reason));
		}
		if (explained != shortage) {
			return java.util.Optional.empty();
		}
		return java.util.Optional.of(ReceiptReviewRules.shortage(explained, rows, targets));
	}

	// 구매 확정

	/** 수동 확정의 분석 활용 여부. 영수증 슬롯이 등록된 적 없으면 {@code NO_RECEIPT}, 있으면 {@code NOT_USED}다. */
	@Transactional(propagation = Propagation.MANDATORY)
	public AnalysisUsage manualUsage(long recruitmentId) {
		return receipts.findByRecruitmentId(recruitmentId).isPresent() ? AnalysisUsage.NOT_USED
				: AnalysisUsage.NO_RECEIPT;
	}

	/**
	 * AI 활용 확정 조건(계약서 §4). 구매 도메인의 기존 조건을 통과한 뒤 같은 확정 트랜잭션에서 호출한다. 현재 리비전의 최신 유효
	 * 성공본이고 두 버전이 같으며, 같은 리비전의 재분석이 진행 중이 아니고, 불일치·확인 불가 비교 항목과 미연결 줄이 모두
	 * 검토되어 있어야 한다. 부족분 검토는 같은 조합 구매 대상 전체의 현재 실제 구매 수량과 고른 품목의 미구매 사유로 다시 만들어
	 * 같은지 확인한다.
	 *
	 * @return 활용할 분석. 호출하는 쪽이 확정 후 {@link ReceiptAnalysis#markUsed}를 부른다
	 */
	@Transactional(propagation = Propagation.MANDATORY)
	public ReceiptAnalysis requireAiConfirmable(Recruitment recruitment, long receiptRevision, long analysisId,
			long comparisonVersion, long editVersion, Instant now) {
		Receipt receipt = receipts.findByRecruitmentId(recruitment.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		ReceiptImage current = images.findByCurrentReceiptId(receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		if (receiptRevision != current.getId().revision()) {
			throw new BusinessException(ErrorCode.RECEIPT_REVISION_CONFLICT);
		}
		ReceiptAnalysis analysis = analyses.findById(analysisId)
				.filter(found -> found.getReceiptId() == receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		requireEffective(current, analysis, now);
		if (!analysis.hasVersions(comparisonVersion, editVersion)) {
			throw new BusinessException(ErrorCode.RECEIPT_EDIT_CONFLICT);
		}
		ReceiptAnalysisResponse.Snapshot snapshot = details.read(analysisId, SnapshotSlot.CURRENT);
		boolean unreviewed = snapshot.lines().stream()
				.anyMatch(line -> ReceiptReviewRules.reviewable(line) && line.review() == null)
				|| snapshot.comparisonItems().stream()
						.anyMatch(item -> ReceiptReviewRules.reviewable(item) && item.review() == null);
		if (unreviewed) {
			throw new BusinessException(ErrorCode.RECEIPT_REVIEW_REQUIRED);
		}
		for (Item item : snapshot.comparisonItems()) {
			if (item.review() == null || !ReceiptReviewRules.SHORTAGE.equals(ReceiptReviewRules.type(item.review()))) {
				continue;
			}
			boolean stillExplained = ReceiptReviewRules.hasShortage(item)
					&& shortageReview(recruitment, item, ReceiptReviewRules.orderItemIds(item.review()))
							.filter(item.review()::equals).isPresent();
			if (!stillExplained) {
				throw new BusinessException(ErrorCode.RECEIPT_REVIEW_REQUIRED);
			}
		}
		return analysis;
	}

	// 공통

	/**
	 * 수정·검토 공통 조건. 모집 잠금 → 담당자 → 구매 진행 중 → 영수증·분석 소속 → 현재 리비전 → 최신 유효 성공본 → 같은 리비전의
	 * 재분석 없음 → 편집 버전 순이다.
	 */
	private Editable editable(long memberId, long recruitmentId, long analysisId, long receiptRevision,
			long expectedEditVersion, Instant now) {
		Recruitment recruitment = recruitments.findByIdForUpdate(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECRUITMENT_NOT_FOUND));
		ReceiptImageTransactions.requireHost(recruitment, memberId);
		ReceiptImageTransactions.requireReadable(recruitment, now);
		recruitment.requirePurchasing(now);
		Receipt receipt = receipts.findByRecruitmentId(recruitmentId)
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		ReceiptAnalysis analysis = analyses.findById(analysisId)
				.filter(found -> found.getReceiptId() == receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_FOUND));
		ReceiptImage current = images.findByCurrentReceiptId(receipt.getId())
				.orElseThrow(() -> new BusinessException(ErrorCode.RECEIPT_NOT_FOUND));
		if (receiptRevision != current.getId().revision()) {
			throw new BusinessException(ErrorCode.RECEIPT_REVISION_CONFLICT);
		}
		requireEffective(current, analysis, now);
		if (analysis.getEditVersion() != expectedEditVersion) {
			throw new BusinessException(ErrorCode.RECEIPT_EDIT_CONFLICT);
		}
		return new Editable(recruitment, analysis);
	}

	/** 현재 리비전의 최신 유효 성공본이고, 같은 리비전의 재분석이 진행 중이 아니다. */
	private void requireEffective(ReceiptImage current, ReceiptAnalysis analysis, Instant now) {
		if (analysis.getReceiptRevision() == current.getId().revision() && !now.isBefore(current.getDetailExpiresAt())) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_EXPIRED);
		}
		boolean effective = queries.effective(current, now).filter(found -> found.getId() == analysis.getId())
				.isPresent();
		if (!effective) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_NOT_EFFECTIVE);
		}
		boolean reanalyzing = analyses.findByActiveReceiptId(analysis.getReceiptId())
				.filter(active -> active.getReceiptRevision() == current.getId().revision()).isPresent();
		if (reanalyzing) {
			throw new BusinessException(ErrorCode.RECEIPT_ANALYSIS_IN_PROGRESS);
		}
	}

	private static long revision(@Nullable Long value) {
		if (value == null || value < 1 || value > Receipt.MAX_REVISION) {
			throw invalidInput();
		}
		return value;
	}

	private static long version(@Nullable Long value) {
		if (value == null || value < 0 || value > Receipt.MAX_REVISION) {
			throw invalidInput();
		}
		return value;
	}

	private static BusinessException invalidInput() {
		return new BusinessException(ErrorCode.INVALID_INPUT);
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private record Editable(Recruitment recruitment, ReceiptAnalysis analysis) {
	}

	private record Change(int lineNo, @Nullable String normalizedMenuName,
			ExtractedLineV1.@Nullable Temperature temperature, @Nullable String sizeLabel,
			@Nullable List<String> options, @Nullable Integer quantity, LineEdit.Decision decision) {
	}

	private record ReviewTarget(@Nullable Integer lineNo, @Nullable String targetKey) {
	}

}
