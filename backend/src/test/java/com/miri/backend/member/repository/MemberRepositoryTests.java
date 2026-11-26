package com.miri.backend.member.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.config.JpaConfig;
import com.miri.backend.member.domain.Member;

import jakarta.persistence.EntityManager;

@DataJpaTest
@Import({ TestcontainersConfiguration.class, JpaConfig.class })
class MemberRepositoryTests {

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private EntityManager entityManager;

	@Test
	void savesAndReloadsMember() {
		Member saved = saveMember("kim@example.com", "kim");

		Member found = memberRepository.findById(saved.getId()).orElseThrow();

		assertThat(found).isNotSameAs(saved);
		assertThat(found.getEmail()).isEqualTo("kim@example.com");
		assertThat(found.getNickname()).isEqualTo("kim");
	}

	@Test
	void findsMemberByEmail() {
		Member saved = saveMember("kim@example.com", "kim");

		assertThat(memberRepository.findByEmail("kim@example.com"))
				.hasValueSatisfying(found -> assertThat(found.getId()).isEqualTo(saved.getId()));
	}

	@Test
	void returnsEmptyWhenEmailDoesNotExist() {
		saveMember("kim@example.com", "kim");

		assertThat(memberRepository.findByEmail("lee@example.com")).isEmpty();
	}

	@Test
	void checksEmailExistenceByExactNormalizedValue() {
		saveMember("kim@example.com", "kim");

		assertThat(memberRepository.existsByEmail("kim@example.com")).isTrue();
		assertThat(memberRepository.existsByEmail("lee@example.com")).isFalse();
		assertThat(memberRepository.existsByEmail("KIM@example.com")).isFalse();
	}

	@Test
	void checksNicknameExistenceIgnoringCaseOnly() {
		saveMember("kim@example.com", "kim");

		assertThat(memberRepository.existsByNickname("kim")).isTrue();
		assertThat(memberRepository.existsByNickname("KIM")).isTrue();
		assertThat(memberRepository.existsByNickname("kím")).isFalse();
		assertThat(memberRepository.existsByNickname("lee")).isFalse();
	}

	@Test
	void excludesOwnIdWhenCheckingNickname() {
		Member kim = saveMember("kim@example.com", "kim");
		Member lee = saveMember("lee@example.com", "lee");

		assertThat(memberRepository.existsByNicknameAndIdNot("Kim", kim.getId())).isFalse();
		assertThat(memberRepository.existsByNicknameAndIdNot("Kim", lee.getId())).isTrue();
	}

	@Test
	void rejectsDuplicateEmailByUniqueConstraint() {
		saveMember("kim@example.com", "kim");

		assertThatThrownBy(() -> memberRepository.save(Member.create("kim@example.com", "lee")))
				.isInstanceOf(DataIntegrityViolationException.class)
				.satisfies(exception -> assertUniqueViolation(exception, "member.uk_member_email"));
	}

	@Test
	void rejectsDuplicateNicknameDifferingOnlyInCaseByUniqueConstraint() {
		saveMember("kim@example.com", "kim");

		assertThatThrownBy(() -> memberRepository.save(Member.create("lee@example.com", "KIM")))
				.isInstanceOf(DataIntegrityViolationException.class)
				.satisfies(exception -> assertUniqueViolation(exception, "member.uk_member_nickname"));
	}

	@Test
	void rejectsNicknameChangeToDuplicateByUniqueConstraint() {
		saveMember("kim@example.com", "kim");
		Member lee = memberRepository.findById(saveMember("lee@example.com", "lee").getId()).orElseThrow();

		lee.changeNickname("Kim");

		assertThatThrownBy(() -> memberRepository.flush())
				.isInstanceOf(DataIntegrityViolationException.class)
				.satisfies(exception -> assertUniqueViolation(exception, "member.uk_member_nickname"));
	}

	private Member saveMember(String email, String nickname) {
		Member member = memberRepository.save(Member.create(email, nickname));
		entityManager.flush();
		entityManager.clear();
		return member;
	}

	private static void assertUniqueViolation(Throwable exception, String constraintName) {
		assertThat(exception.getCause()).isInstanceOfSatisfying(ConstraintViolationException.class, cause -> {
			assertThat(cause.getKind()).isEqualTo(ConstraintKind.UNIQUE);
			assertThat(cause.getConstraintName()).isEqualTo(constraintName);
			assertThat(cause.getErrorCode()).isEqualTo(1062);
		});
	}

}
