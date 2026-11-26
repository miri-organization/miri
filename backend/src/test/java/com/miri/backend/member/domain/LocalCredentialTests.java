package com.miri.backend.member.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class LocalCredentialTests {

	private static final String PASSWORD_HASH = "{bcrypt}test-hash";

	private final Member member = Member.create("kim@example.com", "kim");

	@Test
	void referencesMemberWithoutAssigningIdItself() {
		LocalCredential credential = LocalCredential.create(member, PASSWORD_HASH);

		assertThat(credential.getMember()).isSameAs(member);
		assertThat(credential.getPasswordHash()).isEqualTo(PASSWORD_HASH);
		assertThat(credential.getMemberId()).isNull();
	}

	@Test
	void rejectsCreationWithoutMember() {
		assertThatIllegalArgumentException().isThrownBy(() -> LocalCredential.create(null, PASSWORD_HASH));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", " " })
	void rejectsCreationWithoutPasswordHash(String passwordHash) {
		assertThatIllegalArgumentException().isThrownBy(() -> LocalCredential.create(member, passwordHash));
	}

	@Test
	void doesNotExposePasswordHashInToString() {
		assertThat(LocalCredential.create(member, PASSWORD_HASH).toString()).doesNotContain(PASSWORD_HASH);
	}

}
