package com.miri.backend.receipt;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;

import com.miri.backend.participation.OrderTestData;

import tools.jackson.databind.json.JsonMapper;

/**
 * 영수증 분석 저장·조회 테스트 데이터. 이미지 파일은 분석기를 호출하지 않으므로 만들지 않고 이미지 행만 넣는다.
 *
 * <p>카탈로그는 {@link OrderTestData}의 카페 1을 쓴다. 메뉴 101 크로플은 옵션이 없어 원문 근거만으로 한 조합이 된다.
 */
final class ReceiptAnalysisTestData {

	static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	static final Instant UPLOADED = Instant.parse("2026-12-01T04:30:00Z");

	static final Instant FILE_EXPIRES = UPLOADED.plusSeconds(3600);

	static final Instant DETAIL_EXPIRES = UPLOADED.plusSeconds(7200);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final JdbcTemplate jdbc;

	ReceiptAnalysisTestData(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	long purchasingRecruitment(long host) {
		return insert("""
				INSERT INTO recruitment (host_id, cafe_id, title, pickup_place, deadline_at, expected_return_at,
				  max_quantity, ordered_quantity, status, closed_at, purchase_started_at, created_at, updated_at)
				VALUES (?, ?, '분석 테스트', '도서관', '2026-12-01 04:00:00', '2026-12-01 08:00:00',
				  20, 0, 'PURCHASING', '2026-12-01 04:00:00', '2026-12-01 04:10:00',
				  '2026-12-01 03:00:00', '2026-12-01 04:10:00')
				""", host, OrderTestData.CAFE);
	}

	void confirmPurchase(long recruitmentId) {
		jdbc.update("UPDATE recruitment SET status = 'PURCHASE_CONFIRMED', confirmed_at = '2026-12-01 04:50:00' "
				+ "WHERE id = ?", recruitmentId);
	}

	void paid(long recruitmentId, long memberId) {
		jdbc.update("""
				INSERT INTO payment (recruitment_id, member_id, order_id, provider, amount, order_fingerprint,
				  status, payment_key, confirm_idempotency_key, partial_cancelable, approved_at, created_at, updated_at)
				VALUES (?, ?, ?, 'FAKE', 3000, ?, 'PAID', ?, ?, TRUE, ?, ?, ?)
				""", recruitmentId, memberId, UUID.randomUUID().toString(), new byte[32],
				UUID.randomUUID().toString(), bytes(UUID.randomUUID()), utc(UPLOADED), utc(UPLOADED), utc(UPLOADED));
	}

	long participation(long recruitmentId, long memberId) {
		return insert("""
				INSERT INTO participation (recruitment_id, member_id, created_at, updated_at)
				VALUES (?, ?, '2026-12-01 03:30:00', '2026-12-01 03:30:00')
				""", recruitmentId, memberId);
	}

	/** 옵션은 {@code {optionId, groupName, optionName}} 순서의 배열이다. 가격은 비교 입력이 아니므로 고정값을 쓴다. */
	long orderItem(long participationId, long menuId, String menuName, int quantity, Object[]... options) {
		long id = insert("""
				INSERT INTO order_item (participation_id, menu_id, menu_name, base_price, unit_price, quantity,
				  created_at, updated_at)
				VALUES (?, ?, ?, 1000, 1000, ?, '2026-12-01 03:30:00', '2026-12-01 03:30:00')
				""", participationId, menuId, menuName, quantity);
		for (Object[] option : options) {
			jdbc.update("""
					INSERT INTO order_item_option (order_item_id, menu_option_id, group_name, option_name, extra_price)
					VALUES (?, ?, ?, ?, 0)
					""", id, option[0], option[1], option[2]);
		}
		return id;
	}

	/** 첫 등록. 리비전 1을 현재 이미지로 넣는다. */
	long receipt(long recruitmentId) {
		long receiptId = insert("""
				INSERT INTO receipt (recruitment_id, last_revision, created_at, updated_at)
				VALUES (?, 1, ?, ?)
				""", recruitmentId, utc(UPLOADED), utc(UPLOADED));
		image(receiptId, 1, true);
		return receiptId;
	}

	/** 교체. 이전 현재 행을 내리고 다음 리비전을 현재로 넣는다(계약서 §1 교체 순서). */
	long replace(long receiptId) {
		long revision = jdbc.queryForObject("SELECT last_revision FROM receipt WHERE id = ?", Long.class, receiptId)
				+ 1;
		jdbc.update("UPDATE receipt_image SET is_current = 0 WHERE receipt_id = ? AND is_current = 1", receiptId);
		image(receiptId, revision, true);
		jdbc.update("UPDATE receipt SET last_revision = ? WHERE id = ?", revision, receiptId);
		return revision;
	}

	private void image(long receiptId, long revision, boolean current) {
		jdbc.update("""
				INSERT INTO receipt_image (receipt_id, revision, is_current, storage_key, content_type, byte_size, width,
				  height, upload_request_key, upload_request_hash, uploaded_at, file_expires_at, detail_expires_at,
				  next_delete_at)
				VALUES (?, ?, ?, ?, 'image/png', 1000, 400, 300, ?, ?, ?, ?, ?, ?)
				""", receiptId, revision, current ? 1 : 0, bytes(UUID.randomUUID()), bytes(UUID.randomUUID()),
				new byte[32], utc(UPLOADED), utc(FILE_EXPIRES), utc(DETAIL_EXPIRES), utc(FILE_EXPIRES));
	}

	long count(String table) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
	}

	/** FK가 RESTRICT이므로 줄, 비교 항목, 시도, 이미지, 영수증 순으로 지운다. */
	void deleteAll() {
		jdbc.update("DELETE FROM analysis_line");
		jdbc.update("DELETE FROM comparison_item");
		jdbc.update("DELETE FROM receipt_analysis");
		jdbc.update("DELETE FROM receipt_image");
		jdbc.update("DELETE FROM receipt");
	}

	static Map<String, Object> line(String rawText, String name, String temperature, List<String> options,
			Integer quantity, String... issues) {
		Map<String, Object> line = new LinkedHashMap<>();
		line.put("kind", "ITEM");
		line.put("rawText", rawText);
		line.put("rawItemName", name);
		line.put("normalizedMenuName", name);
		line.put("temperature", temperature);
		line.put("size", null);
		line.put("options", options);
		line.put("quantity", quantity);
		line.put("issues", List.of(issues));
		return line;
	}

	@SafeVarargs
	static byte[] extraction(String coverage, Map<String, Object>... lines) {
		Map<String, Object> document = new LinkedHashMap<>();
		document.put("schemaVersion", 1);
		document.put("coverage", coverage);
		document.put("lines", List.of(lines));
		return JSON.writeValueAsBytes(document);
	}

	/** DATETIME(6)에는 UTC 시각을 저장한다. JDBC 드라이버가 시간대 변환을 하지 않도록 LocalDateTime으로 넘긴다. */
	static LocalDateTime utc(Instant instant) {
		return LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
	}

	static byte[] bytes(UUID uuid) {
		return java.nio.ByteBuffer.allocate(16).putLong(uuid.getMostSignificantBits())
				.putLong(uuid.getLeastSignificantBits()).array();
	}

	private long insert(String sql, Object... args) {
		var keys = new GeneratedKeyHolder();
		jdbc.update(connection -> {
			PreparedStatement statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
			for (int i = 0; i < args.length; i++) {
				statement.setObject(i + 1, args[i]);
			}
			return statement;
		}, keys);
		return Objects.requireNonNull(keys.getKey()).longValue();
	}

}
