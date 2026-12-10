package com.miri.backend.recruitment;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.Objects;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;

import com.miri.backend.cafe.CafeMenuFixture;

/**
 * 모집 테스트용 회원·카페 데이터. 로그인 흐름은 회원 테스트가 검증하므로 여기서는 회원 행만 넣는다.
 */
public record RecruitmentFixture(JdbcTemplate jdbcTemplate) {

	public long member(String email, String nickname) {
		KeyHolder keyHolder = new GeneratedKeyHolder();
		jdbcTemplate.update(connection -> {
			PreparedStatement statement = connection.prepareStatement("INSERT INTO member "
					+ "(email, email_verified, nickname, created_at, updated_at) "
					+ "VALUES (?, FALSE, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))", Statement.RETURN_GENERATED_KEYS);
			statement.setString(1, email);
			statement.setString(2, nickname);
			return statement;
		}, keyHolder);
		return Objects.requireNonNull(keyHolder.getKey()).longValue();
	}

	public CafeMenuFixture cafes() {
		return new CafeMenuFixture(jdbcTemplate);
	}

	public void setCafeActive(long cafeId, boolean active) {
		jdbcTemplate.update("UPDATE cafe SET is_active = ? WHERE id = ?", active, cafeId);
	}

	/** FK가 RESTRICT이므로 정산·환불·결제, 주문, 참여, 모집, 카탈로그, 회원 순으로 지운다. */
	public void deleteAll() {
		jdbcTemplate.update("DELETE FROM trade_report");
		// 원장은 자기 참조 FK(원본 예약)가 있어 나중 행부터 지운다.
		jdbcTemplate.update("DELETE FROM point_ledger ORDER BY id DESC");
		jdbcTemplate.update("DELETE FROM point_account");
		jdbcTemplate.update("DELETE FROM settlement");
		jdbcTemplate.update("DELETE FROM payment_cancel");
		jdbcTemplate.update("DELETE FROM payment");
		jdbcTemplate.update("DELETE FROM order_item_option");
		jdbcTemplate.update("DELETE FROM order_item");
		jdbcTemplate.update("DELETE FROM participation");
		jdbcTemplate.update("DELETE FROM recruitment");
		cafes().deleteAll();
		jdbcTemplate.update("DELETE FROM local_credential");
		jdbcTemplate.update("DELETE FROM member");
	}

}
