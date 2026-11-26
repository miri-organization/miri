package com.miri.backend.member.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.hibernate.Hibernate;
import org.hibernate.SessionFactory;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.config.JpaConfig;
import com.miri.backend.member.domain.LocalCredential;
import com.miri.backend.member.domain.Member;

import jakarta.persistence.EntityManager;

@DataJpaTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@Import({ TestcontainersConfiguration.class, JpaConfig.class })
class LocalCredentialRepositoryTests {

	private static final String EMAIL = "kim@example.com";

	private static final String PASSWORD_HASH = "{bcrypt}test-hash";

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private LocalCredentialRepository localCredentialRepository;

	@Autowired
	private EntityManager entityManager;

	private Statistics statistics;

	@BeforeEach
	void setUp() {
		statistics = entityManager.getEntityManagerFactory().unwrap(SessionFactory.class).getStatistics();
	}

	@Test
	void findsCredentialBySharedMemberId() {
		Member member = saveMemberWithCredential();

		LocalCredential found = localCredentialRepository.findById(member.getId()).orElseThrow();

		assertThat(found.getMemberId()).isEqualTo(member.getId());
		assertThat(found.getPasswordHash()).isEqualTo(PASSWORD_HASH);
	}

	@Test
	void savesCredentialWithSingleInsert() {
		Member member = saveMember();
		statistics.clear();

		localCredentialRepository.saveAndFlush(LocalCredential.create(member, PASSWORD_HASH));

		assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
	}

	@Test
	void findsCredentialByEmail() {
		Member member = saveMemberWithCredential();

		LocalCredential found = localCredentialRepository.findByMemberEmail(EMAIL).orElseThrow();

		assertThat(found.getMemberId()).isEqualTo(member.getId());
		assertThat(found.getPasswordHash()).isEqualTo(PASSWORD_HASH);
		assertThat(found.getMember().getEmail()).isEqualTo(EMAIL);
	}

	@Test
	void returnsEmptyWhenEmailDoesNotExist() {
		saveMemberWithCredential();

		assertThat(localCredentialRepository.findByMemberEmail("lee@example.com")).isEmpty();
	}

	@Test
	void returnsEmptyWhenMemberHasNoCredential() {
		saveMember();
		flushAndClear();

		assertThat(localCredentialRepository.findByMemberEmail(EMAIL)).isEmpty();
	}

	@Test
	void fetchesCredentialAndMemberWithSingleQuery() {
		saveMemberWithCredential();
		statistics.clear();

		LocalCredential found = localCredentialRepository.findByMemberEmail(EMAIL).orElseThrow();
		assertThat(Hibernate.isInitialized(found.getMember())).isTrue();
		found.getMember().getNickname();

		assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
	}

	@Test
	void rejectsSecondCredentialForSameMemberByPrimaryKey() {
		Member member = saveMemberWithCredential();
		LocalCredential second = LocalCredential.create(
				memberRepository.findById(member.getId()).orElseThrow(), "{bcrypt}other-hash");

		assertThatThrownBy(() -> localCredentialRepository.saveAndFlush(second))
				.isInstanceOf(DataIntegrityViolationException.class)
				.satisfies(exception -> assertThat(exception.getCause()).isInstanceOfSatisfying(
						ConstraintViolationException.class,
						cause -> assertThat(cause.getConstraintName()).isEqualTo("local_credential.PRIMARY")));
	}

	private Member saveMember() {
		return memberRepository.save(Member.create(EMAIL, "kim"));
	}

	private Member saveMemberWithCredential() {
		Member member = saveMember();
		localCredentialRepository.save(LocalCredential.create(member, PASSWORD_HASH));
		flushAndClear();
		return member;
	}

	private void flushAndClear() {
		entityManager.flush();
		entityManager.clear();
	}

}
