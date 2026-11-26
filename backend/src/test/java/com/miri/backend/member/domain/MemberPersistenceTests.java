package com.miri.backend.member.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.config.JpaConfig;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceUnitUtil;

@DataJpaTest(properties = "spring.jpa.properties.hibernate.session_factory.statement_inspector="
		+ "com.miri.backend.member.domain.SqlRecorder")
@Import({ TestcontainersConfiguration.class, JpaConfig.class })
class MemberPersistenceTests {

	private static final String PASSWORD_HASH = "{bcrypt}test-hash";

	private static final Instant CREATED = Instant.parse("2026-11-25T15:30:00.123456Z");

	private static final MutableClock CLOCK = new MutableClock();

	@TestBean
	private Clock clock;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(CREATED.plusNanos(789));
		SqlRecorder.clear();
	}

	@Test
	void validatesSchemaInsteadOfGeneratingIt() {
		assertThat(entityManager.getEntityManagerFactory().getProperties())
				.containsEntry("hibernate.hbm2ddl.auto", "validate");
	}

	@Test
	void jpaAndJdbcUseTheSameTestDatabase() {
		String sql = "SELECT CONCAT(@@server_uuid, '/', DATABASE())";

		assertThat(entityManager.createNativeQuery(sql, String.class).getSingleResult())
				.isEqualTo(jdbcTemplate.queryForObject(sql, String.class))
				.asString().endsWith("/miri_test");
	}

	@Test
	void identityInsertsMemberAtPersist() {
		Member member = Member.create("kim@example.com", "kim");

		entityManager.persist(member);

		assertThat(member.getId()).isNotNull();
		assertThat(entityManager.contains(member)).isTrue();
		assertThat(SqlRecorder.statements()).singleElement().asString().startsWith("insert into member ");
	}

	@Test
	void sharesMemberIdAndDelaysCredentialInsertUntilFlush() {
		Member member = persistMember();
		LocalCredential credential = LocalCredential.create(member, PASSWORD_HASH);
		SqlRecorder.clear();

		entityManager.persist(credential);

		assertThat(credential.getMemberId()).isEqualTo(member.getId());
		assertThat(SqlRecorder.statements()).isEmpty();

		entityManager.flush();

		assertThat(SqlRecorder.statements()).singleElement().asString().startsWith("insert into local_credential ");
	}

	@Test
	void reloadsMemberAndCredentialFromDatabase() {
		Member member = persistMember();
		entityManager.persist(LocalCredential.create(member, PASSWORD_HASH));
		flushAndClear();

		Map<String, Object> row = jdbcTemplate.queryForMap("""
				SELECT m.email, m.email_verified, m.nickname, c.password_hash
				FROM member m JOIN local_credential c ON c.member_id = m.id
				WHERE m.id = ?""", member.getId());
		assertThat(row).containsEntry("email", "kim@example.com")
				.containsEntry("email_verified", false)
				.containsEntry("nickname", "kim")
				.containsEntry("password_hash", PASSWORD_HASH);

		Member found = entityManager.find(Member.class, member.getId());
		LocalCredential foundCredential = entityManager.find(LocalCredential.class, member.getId());
		assertThat(found).isNotSameAs(member);
		assertThat(found.getEmail()).isEqualTo("kim@example.com");
		assertThat(found.isEmailVerified()).isFalse();
		assertThat(foundCredential.getPasswordHash()).isEqualTo(PASSWORD_HASH);
		assertThat(foundCredential.getMember()).isSameAs(found);
	}

	@Test
	void removingCredentialKeepsMember() {
		Member member = persistMember();
		LocalCredential credential = LocalCredential.create(member, PASSWORD_HASH);
		entityManager.persist(credential);
		entityManager.flush();

		entityManager.remove(credential);
		flushAndClear();

		assertThat(entityManager.find(LocalCredential.class, member.getId())).isNull();
		assertThat(entityManager.find(Member.class, member.getId())).isNotNull();
	}

	@Test
	void dirtyCheckingUpdatesNickname() {
		Member member = persistMember();
		flushAndClear();
		Member found = entityManager.find(Member.class, member.getId());
		SqlRecorder.clear();

		found.changeNickname("Kim");
		entityManager.flush();

		assertThat(SqlRecorder.statements()).singleElement().asString().startsWith("update member set ");
		assertThat(nicknameInDatabase(member)).isEqualTo("Kim");
	}

	@Test
	void doesNotUpdateWhenNicknameIsUnchanged() {
		Member member = persistMember();
		flushAndClear();
		Member found = entityManager.find(Member.class, member.getId());
		SqlRecorder.clear();

		found.changeNickname("kim");
		entityManager.flush();

		assertThat(SqlRecorder.statements()).isEmpty();
	}

	@Test
	void loadsMemberLazilyFromCredential() {
		Member member = persistMember();
		entityManager.persist(LocalCredential.create(member, PASSWORD_HASH));
		flushAndClear();
		PersistenceUnitUtil unitUtil = entityManager.getEntityManagerFactory().getPersistenceUnitUtil();

		LocalCredential credential = entityManager.find(LocalCredential.class, member.getId());

		assertThat(unitUtil.isLoaded(credential, "member")).isFalse();
		assertThat(credential.getMember().getId()).isEqualTo(member.getId());
		assertThat(SqlRecorder.statements()).filteredOn(sql -> sql.startsWith("select"))
				.singleElement().asString().contains("from local_credential ").doesNotContain("member m");

		assertThat(credential.getMember().getNickname()).isEqualTo("kim");
		assertThat(unitUtil.isLoaded(credential, "member")).isTrue();
		assertThat(SqlRecorder.statements()).filteredOn(sql -> sql.startsWith("select")).hasSize(2);
	}

	@Test
	void findingMemberDoesNotQueryCredential() {
		Member member = persistMember();
		entityManager.persist(LocalCredential.create(member, PASSWORD_HASH));
		flushAndClear();
		SqlRecorder.clear();

		entityManager.find(Member.class, member.getId());

		assertThat(SqlRecorder.statements()).singleElement().asString()
				.contains("from member ").doesNotContain("local_credential");
	}

	@Test
	void executesOnlyTwoInsertsForSignUp() {
		Member member = persistMember();
		entityManager.persist(LocalCredential.create(member, PASSWORD_HASH));
		entityManager.flush();

		assertThat(SqlRecorder.statements()).hasSize(2).allMatch(sql -> sql.startsWith("insert into "));
	}

	@Test
	void recordsCreationTimeInMicroseconds() {
		Member member = persistMember();
		LocalCredential credential = LocalCredential.create(member, PASSWORD_HASH);
		entityManager.persist(credential);
		flushAndClear();

		assertThat(member.getCreatedAt()).isEqualTo(CREATED);
		assertThat(member.getUpdatedAt()).isEqualTo(CREATED);
		assertThat(credential.getCreatedAt()).isEqualTo(CREATED);
		assertThat(credential.getUpdatedAt()).isEqualTo(CREATED);
		assertThat(timestampsInDatabase("member", "id", member)).isEqualTo(
				"2026-11-25 15:30:00.123456/2026-11-25 15:30:00.123456");
		assertThat(timestampsInDatabase("local_credential", "member_id", member)).isEqualTo(
				"2026-11-25 15:30:00.123456/2026-11-25 15:30:00.123456");

		Member found = entityManager.find(Member.class, member.getId());
		assertThat(found.getCreatedAt()).isEqualTo(member.getCreatedAt());
		assertThat(found.getUpdatedAt()).isEqualTo(member.getUpdatedAt());
	}

	@Test
	void updatesOnlyModificationTimeWhenNicknameChanges() {
		Member member = persistMember();
		flushAndClear();
		Member found = entityManager.find(Member.class, member.getId());
		SqlRecorder.clear();

		CLOCK.set(CREATED.plusSeconds(60));
		found.changeNickname("Kim");
		entityManager.flush();

		assertThat(found.getUpdatedAt()).isEqualTo(CREATED.plusSeconds(60));
		assertThat(SqlRecorder.statements()).singleElement().asString()
				.contains("updated_at=?").doesNotContain("created_at");
		assertThat(timestampsInDatabase("member", "id", member)).isEqualTo(
				"2026-11-25 15:30:00.123456/2026-11-25 15:31:00.123456");
	}

	@Test
	void keepsModificationTimeWhenNothingChanges() {
		Member member = persistMember();
		flushAndClear();
		Member found = entityManager.find(Member.class, member.getId());

		CLOCK.set(CREATED.plusSeconds(60));
		found.changeNickname("kim");
		entityManager.flush();

		assertThat(timestampsInDatabase("member", "id", member)).isEqualTo(
				"2026-11-25 15:30:00.123456/2026-11-25 15:30:00.123456");
	}

	@Test
	void neverUpdatesCreationTimeInDatabase() {
		Member member = persistMember();
		flushAndClear();
		Member found = entityManager.find(Member.class, member.getId());

		ReflectionTestUtils.setField(found, "createdAt", Instant.EPOCH);
		found.changeNickname("Kim");
		entityManager.flush();

		assertThat(nicknameInDatabase(member)).isEqualTo("Kim");
		assertThat(timestampsInDatabase("member", "id", member)).startsWith("2026-11-25 15:30:00.123456/");
	}

	private Member persistMember() {
		Member member = Member.create("kim@example.com", "kim");
		entityManager.persist(member);
		return member;
	}

	private void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}

	private String timestampsInDatabase(String table, String idColumn, Member member) {
		return jdbcTemplate.queryForObject(
				"SELECT CONCAT(CAST(created_at AS CHAR), '/', CAST(updated_at AS CHAR)) FROM %s WHERE %s = ?"
						.formatted(table, idColumn),
				String.class, member.getId());
	}

	private String nicknameInDatabase(Member member) {
		return jdbcTemplate.queryForObject("SELECT nickname FROM member WHERE id = ?", String.class, member.getId());
	}

}
