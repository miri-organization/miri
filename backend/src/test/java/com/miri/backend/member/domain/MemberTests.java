package com.miri.backend.member.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class MemberTests {

	@Test
	void createsMemberWithoutIdAndWithUnverifiedEmail() {
		Member member = Member.create("kim@example.com", "kim");

		assertThat(member.getId()).isNull();
		assertThat(member.getEmail()).isEqualTo("kim@example.com");
		assertThat(member.getNickname()).isEqualTo("kim");
		assertThat(member.isEmailVerified()).isFalse();
	}

	@Test
	void changesNickname() {
		Member member = Member.create("kim@example.com", "kim");

		member.changeNickname("Kim");

		assertThat(member.getNickname()).isEqualTo("Kim");
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", " " })
	void rejectsCreationWithoutEmail(String email) {
		assertThatIllegalArgumentException().isThrownBy(() -> Member.create(email, "kim"));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", " " })
	void rejectsCreationWithoutNickname(String nickname) {
		assertThatIllegalArgumentException().isThrownBy(() -> Member.create("kim@example.com", nickname));
	}

	@ParameterizedTest
	@NullSource
	@ValueSource(strings = { "", " " })
	void keepsNicknameWhenNewNicknameIsMissing(String nickname) {
		Member member = Member.create("kim@example.com", "kim");

		assertThatIllegalArgumentException().isThrownBy(() -> member.changeNickname(nickname));
		assertThat(member.getNickname()).isEqualTo("kim");
	}

}
