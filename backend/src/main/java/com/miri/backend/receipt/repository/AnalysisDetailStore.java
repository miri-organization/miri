package com.miri.backend.receipt.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.miri.backend.receipt.analysis.ExtractedLineV1;
import com.miri.backend.receipt.comparison.AnalysisLineResult;
import com.miri.backend.receipt.comparison.ComparisonItem;
import com.miri.backend.receipt.comparison.OptionLabel;
import com.miri.backend.receipt.comparison.ReceiptComparison;
import com.miri.backend.receipt.comparison.TargetKey;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;

import lombok.RequiredArgsConstructor;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 분석 상세 행({@code comparison_item}, {@code analysis_line})의 저장과 조회.
 *
 * <p>상세 행은 한 슬롯을 통째로 쓰는 값 묶음이고 행 단위의 상태 변화가 없다. 또 {@code BINARY(32)} 연결 키를 포함한 복합 키와
 * 다른 테이블을 가리키는 복합 FK를 가진다. 그래서 엔티티로 매핑하지 않고 SQL을 직접 쓴다. 호출한 쪽의 JPA 트랜잭션에 같은 연결로
 * 참여하므로 시도 상태 변경과 함께 커밋되거나 롤백된다. 줄의 복합 FK가 비교 항목을 가리키므로 비교 항목을 먼저 넣는다.
 *
 * <p>JSON 컬럼은 이 클래스의 전용 매퍼로 쓰고 읽어 전역 Jackson 설정과 무관하게 같은 표현을 유지한다.
 */
@Repository
@RequiredArgsConstructor
public class AnalysisDetailStore {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final HexFormat HEX = HexFormat.of();

	private final JdbcClient jdbc;

	/** 한 슬롯의 비교 항목과 줄을 저장한다. 같은 슬롯이 이미 있으면 기본 키 충돌로 실패한다. */
	public void insert(long analysisId, SnapshotSlot slot, ReceiptComparison comparison) {
		insert(analysisId, slot, comparison, Map.of(), Map.of());
	}

	/**
	 * 최신본을 통째로 다시 쓴다(계약서 §1 쓰기 순서). 줄 삭제 → 비교 삭제 → 비교 INSERT → 줄 INSERT 순이며 버전 증가는 호출하는
	 * 쪽이 같은 트랜잭션에서 한다. 유지할 검토는 대상별로 넘긴다. {@code INITIAL}은 건드리지 않는다.
	 */
	public void replaceCurrent(long analysisId, ReceiptComparison comparison, Map<Integer, Review> lineReviews,
			Map<TargetKey, Review> itemReviews) {
		jdbc.sql("DELETE FROM analysis_line WHERE analysis_id = ? AND snapshot_slot = 'CURRENT'").param(analysisId)
				.update();
		jdbc.sql("DELETE FROM comparison_item WHERE analysis_id = ? AND snapshot_slot = 'CURRENT'").param(analysisId)
				.update();
		insert(analysisId, SnapshotSlot.CURRENT, comparison, lineReviews, itemReviews);
	}

	/**
	 * 보관 기한이 지난 상세를 두 슬롯 모두 지운다(계약서 §7 순서: 줄 → 비교). 원문, 비교 결과, 검토가 함께 지워진다. 시도 행의
	 * 삭제 표시는 호출하는 쪽이 같은 트랜잭션에서 한다.
	 */
	public void deleteDetail(long analysisId) {
		jdbc.sql("DELETE FROM analysis_line WHERE analysis_id = ?").param(analysisId).update();
		jdbc.sql("DELETE FROM comparison_item WHERE analysis_id = ?").param(analysisId).update();
	}

	/** 최신본 줄 하나의 검토를 바꾼다. null이면 지운다. */
	public void setLineReview(long analysisId, int lineNo, @Nullable Review review) {
		int updated = jdbc.sql("""
				UPDATE analysis_line SET review = ?, reviewed_at = ?
				WHERE analysis_id = ? AND snapshot_slot = 'CURRENT' AND line_no = ?
				""").params(reviewJson(review), reviewedAt(review), analysisId, lineNo).update();
		requireOne(updated);
	}

	/** 최신본 비교 항목 하나의 검토를 바꾼다. null이면 지운다. */
	public void setItemReview(long analysisId, TargetKey key, @Nullable Review review) {
		int updated = jdbc.sql("""
				UPDATE comparison_item SET review = ?, reviewed_at = ?
				WHERE analysis_id = ? AND snapshot_slot = 'CURRENT' AND target_key = ?
				""").params(reviewJson(review), reviewedAt(review), analysisId, key.bytes()).update();
		requireOne(updated);
	}

	private void insert(long analysisId, SnapshotSlot slot, ReceiptComparison comparison,
			Map<Integer, Review> lineReviews, Map<TargetKey, Review> itemReviews) {
		for (ComparisonItem item : comparison.items()) {
			Review review = itemReviews.get(item.targetKey());
			jdbc.sql("""
					INSERT INTO comparison_item (analysis_id, snapshot_slot, target_key, kind, menu_id, option_ids,
					  menu_name, option_labels, ordered_quantity, known_quantity, receipt_quantity, result, review,
					  reviewed_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
					""")
					.params(analysisId, slot.name(), item.targetKey().bytes(), item.kind().name(),
							item.combination().menuId(), json(item.combination().optionIds()), item.menuName(),
							json(item.optionLabels()), item.orderedQuantity(), item.knownQuantity(),
							item.receiptQuantity(), item.result().name(), reviewJson(review), reviewedAt(review))
					.update();
		}
		for (AnalysisLineResult line : comparison.lines()) {
			Review review = lineReviews.get(line.lineNo());
			ExtractedLineV1 extracted = line.extracted();
			boolean system = extracted == null;
			jdbc.sql("""
					INSERT INTO analysis_line (analysis_id, snapshot_slot, line_no, kind, source, raw_text, raw_item_name,
					  normalized_menu_name, temperature, size_label, options, issues, quantity, match_status, target_key,
					  candidate_scope, candidate_keys, review, reviewed_at)
					VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
					""")
					.params(analysisId, slot.name(), line.lineNo(), line.kind().name(), line.source().name(),
							system ? null : extracted.rawText(), system ? null : extracted.rawItemName(),
							system ? null : extracted.normalizedMenuName(),
							system || extracted.temperature() == null ? null : extracted.temperature().name(),
							system ? null : extracted.size(),
							system || extracted.options() == null ? null : json(extracted.options()),
							json(system ? List.of() : extracted.issues()), line.quantity(), line.matchStatus().name(),
							line.targetKey() == null ? null : line.targetKey().bytes(), line.candidateScope().name(),
							json(line.candidateKeys().stream().map(TargetKey::hex).toList()), reviewJson(review),
							reviewedAt(review))
					.update();
		}
	}

	public ReceiptAnalysisResponse.Snapshot read(long analysisId, SnapshotSlot slot) {
		List<ReceiptAnalysisResponse.Item> items = jdbc.sql("""
				SELECT target_key, kind, menu_id, option_ids, menu_name, option_labels, ordered_quantity, known_quantity,
				  receipt_quantity, result, review, reviewed_at
				FROM comparison_item
				WHERE analysis_id = ? AND snapshot_slot = ?
				ORDER BY kind = 'EXTRA', target_key
				""").params(analysisId, slot.name()).query(AnalysisDetailStore::item).list();
		List<ReceiptAnalysisResponse.Line> lines = jdbc.sql("""
				SELECT line_no, kind, source, raw_text, raw_item_name, normalized_menu_name, temperature, size_label,
				  options, issues, quantity, match_status, target_key, candidate_scope, candidate_keys, review, reviewed_at
				FROM analysis_line
				WHERE analysis_id = ? AND snapshot_slot = ?
				ORDER BY line_no
				""").params(analysisId, slot.name()).query(AnalysisDetailStore::line).list();
		return new ReceiptAnalysisResponse.Snapshot(lines, items);
	}

	private static ReceiptAnalysisResponse.Item item(ResultSet row, int rowNum) throws SQLException {
		return new ReceiptAnalysisResponse.Item(HEX.formatHex(row.getBytes("target_key")),
				ComparisonItem.Kind.valueOf(row.getString("kind")), row.getLong("menu_id"),
				JSON.readValue(row.getString("option_ids"), new TypeReference<List<Long>>() {
				}), row.getString("menu_name"),
				JSON.readValue(row.getString("option_labels"), new TypeReference<List<OptionLabel>>() {
				}), row.getLong("ordered_quantity"), row.getLong("known_quantity"),
				row.getObject("receipt_quantity", Long.class), ComparisonItem.Result.valueOf(row.getString("result")),
				tree(row.getString("review")), instant(row.getObject("reviewed_at", LocalDateTime.class)));
	}

	private static ReceiptAnalysisResponse.Line line(ResultSet row, int rowNum) throws SQLException {
		String temperature = row.getString("temperature");
		String options = row.getString("options");
		byte[] targetKey = row.getBytes("target_key");
		return new ReceiptAnalysisResponse.Line(row.getInt("line_no"),
				ExtractedLineV1.Kind.valueOf(row.getString("kind")),
				AnalysisLineResult.Source.valueOf(row.getString("source")), row.getString("raw_text"),
				row.getString("raw_item_name"), row.getString("normalized_menu_name"),
				temperature == null ? null : ExtractedLineV1.Temperature.valueOf(temperature),
				row.getString("size_label"),
				options == null ? null : JSON.readValue(options, new TypeReference<List<String>>() {
				}), row.getObject("quantity", Integer.class),
				Arrays.stream(JSON.readValue(row.getString("issues"), String[].class))
						.map(ExtractedLineV1.Issue::valueOf).toList(),
				AnalysisLineResult.MatchStatus.valueOf(row.getString("match_status")),
				targetKey == null ? null : HEX.formatHex(targetKey),
				AnalysisLineResult.CandidateScope.valueOf(row.getString("candidate_scope")),
				JSON.readValue(row.getString("candidate_keys"), new TypeReference<List<String>>() {
				}), tree(row.getString("review")), instant(row.getObject("reviewed_at", LocalDateTime.class)));
	}

	/** 저장 형식과 같은 응답 줄. 검토는 비운다. 재비교 전후의 증거 비교에 쓴다. */
	public static ReceiptAnalysisResponse.Line view(AnalysisLineResult line) {
		ExtractedLineV1 extracted = line.extracted();
		boolean system = extracted == null;
		return new ReceiptAnalysisResponse.Line(line.lineNo(), line.kind(), line.source(),
				system ? null : extracted.rawText(), system ? null : extracted.rawItemName(),
				system ? null : extracted.normalizedMenuName(), system ? null : extracted.temperature(),
				system ? null : extracted.size(), system ? null : extracted.options(), line.quantity(),
				system ? List.of() : extracted.issues(), line.matchStatus(),
				line.targetKey() == null ? null : line.targetKey().hex(), line.candidateScope(),
				line.candidateKeys().stream().map(TargetKey::hex).toList(), null, null);
	}

	/** 저장 형식과 같은 응답 비교 항목. 검토는 비운다. */
	public static ReceiptAnalysisResponse.Item view(ComparisonItem item) {
		return new ReceiptAnalysisResponse.Item(item.targetKey().hex(), item.kind(), item.combination().menuId(),
				item.combination().optionIds(), item.menuName(), item.optionLabels(), item.orderedQuantity(),
				item.knownQuantity(), item.receiptQuantity(), item.result(), null, null);
	}

	private static void requireOne(int updated) {
		if (updated != 1) {
			throw new IllegalStateException("Expected one current review target, updated " + updated);
		}
	}

	private static @Nullable String reviewJson(@Nullable Review review) {
		return review == null ? null : JSON.writeValueAsString(review.json());
	}

	private static @Nullable LocalDateTime reviewedAt(@Nullable Review review) {
		return review == null ? null : LocalDateTime.ofInstant(review.reviewedAt(), ZoneOffset.UTC);
	}

		private static String json(Object value) {
		return JSON.writeValueAsString(value);
	}

	private static JsonNode tree(String value) {
		return value == null ? null : JSON.readTree(value);
	}

	/** DATETIME(6)에는 UTC 시각을 저장한다(계약서 §1). JVM 시간대와 무관하게 UTC로 해석한다. */
	private static Instant instant(LocalDateTime utc) {
		return utc == null ? null : utc.toInstant(ZoneOffset.UTC);
	}

	/** 저장할 검토 JSON과 기록 시각. */
	public record Review(JsonNode json, Instant reviewedAt) {

		public Review {
			Objects.requireNonNull(json, "json");
			Objects.requireNonNull(reviewedAt, "reviewedAt");
		}

	}

}
