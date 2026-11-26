package com.miri.backend.member.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Locale;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

class MemberInputPolicyTests {

	@Nested
	class Email {

		@Test
		void stripsAndLowercases() {
			assertThat(EmailPolicy.normalize("  Kim.Lee+Tag@Example.COM 　")).isEqualTo("kim.lee+tag@example.com");
		}

		// strip()은 탭, 줄바꿈과 U+001C~U+001F를 공백으로 보고 지우므로 그 전에 거부해야 한다.
		@ParameterizedTest
		@ValueSource(ints = { 0x00, 0x09, 0x0A, 0x0D, 0x1B, 0x1C, 0x1D, 0x1E, 0x1F, 0x7F })
		void rejectsAsciiControlCharactersAnywhere(int controlCharacter) {
			String c = Character.toString(controlCharacter);

			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize(c + "kim@example.com"));
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize("kim@example.com" + c));
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize(" " + c + " kim@example.com"));
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize("ki" + c + "m@example.com"));
		}

		@Test
		void acceptsCharactersNextToControlRange() {
			// U+0020은 제어 문자가 아닌 공백이므로 앞뒤에서 지운다. U+0021과 U+007E는 허용된 문자다.
			assertThat(EmailPolicy.normalize(" kim@example.com ")).isEqualTo("kim@example.com");
			assertThat(EmailPolicy.normalize("!kim~@example.com")).isEqualTo("!kim~@example.com");
		}

		@Test
		void lowercasesIndependentlyOfDefaultLocale() {
			Locale original = Locale.getDefault();
			try {
				// 터키어 환경에서는 toLowerCase()가 I를 점 없는 i로 바꾼다.
				Locale.setDefault(Locale.of("tr", "TR"));

				assertThat(EmailPolicy.normalize("INFO@EXAMPLE.COM")).isEqualTo("info@example.com");
			}
			finally {
				Locale.setDefault(original);
			}
		}

		@ParameterizedTest
		@ValueSource(strings = { "", "   ", "kim", "kim@", "@example.com", "kim@example", "kim@@example.com",
				"kim lee@example.com", ".kim@example.com", "kim.@example.com", "kim..lee@example.com",
				"kim@-example.com", "kim@example-.com", "kim@example..com", "kim@example.com.", "ki\u0000m@example.com",
				"김@example.com", "kim@예시.com" })
		void rejectsInvalidFormat(String email) {
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize(email));
		}

		@Test
		void checksAsciiBeforeLowercasing() {
			// 켈빈 기호(U+212A)는 소문자로 바꾸면 ASCII k가 된다.
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize("Kim@example.com"));
		}

		@Test
		void limitsLengthTo254AfterStripping() {
			String domain = "." + "d".repeat(60) + "." + "d".repeat(60) + "." + "d".repeat(60) + ".com";
			String email = "a".repeat(64) + "@";
			String longest = email + "d".repeat(254 - email.length() - domain.length()) + domain;

			assertThat(longest).hasSize(254);
			assertThat(EmailPolicy.normalize("  " + longest + "  ")).isEqualTo(longest);
			assertInvalid(ErrorCode.INVALID_EMAIL, () -> EmailPolicy.normalize(
					email + "d".repeat(255 - email.length() - domain.length()) + domain));
		}

	}

	@Nested
	class Nickname {

		@ParameterizedTest
		@ValueSource(strings = { "ab", "가나", "Kim123", "가a1", "12345678901234567890" })
		void acceptsAllowedCharactersAndKeepsCase(String nickname) {
			assertThat(NicknamePolicy.normalize(nickname)).isEqualTo(nickname);
		}

		@Test
		void composesDecomposedHangulBeforeChecking() {
			// 자모 6개(NFD)를 합치면 완성형 2자(NFC)다.
			assertThat(NicknamePolicy.normalize("한글")).isEqualTo("한글");
		}

		@ParameterizedTest
		@ValueSource(strings = { "", "a", "가", "123456789012345678901", " kim", "kim ", "ki m", "kim!", "kim_", "ㄱㄴ",
				"ㅏㅑ", "kím", "漢字", "ａｂ", "😀😀" })
		void rejectsInvalidNickname(String nickname) {
			assertInvalid(ErrorCode.INVALID_NICKNAME, () -> NicknamePolicy.normalize(nickname));
		}

	}

	@Nested
	class Password {

		@ParameterizedTest
		@CsvSource({
				"a, 8", "a, 64",
				// 3바이트 문자 24자 = 72바이트
				"가, 24", "가, 8",
				// 4바이트 문자 18자 = 72바이트. 코드포인트는 18, char 길이는 36이다.
				"😀, 18", "😀, 8" })
		void acceptsWithinBothLimits(String character, int count) {
			assertThatCode(() -> PasswordPolicy.validate(character.repeat(count))).doesNotThrowAnyException();
		}

		@ParameterizedTest
		@CsvSource({
				"a, 0", "a, 7", "a, 65",
				// 75바이트, 76바이트. 코드포인트 제한은 만족한다.
				"가, 25", "😀, 19",
				// char 길이로는 8 이상이지만 코드포인트는 7이다.
				"😀, 7" })
		void rejectsWhenEitherLimitIsViolated(String character, int count) {
			assertInvalid(ErrorCode.INVALID_PASSWORD, () -> PasswordPolicy.validate(character.repeat(count)));
		}

		@Test
		void countsSpacesWithoutTrimming() {
			assertThatCode(() -> PasswordPolicy.validate("  pass  ")).doesNotThrowAnyException();
		}

	}

	private static void assertInvalid(ErrorCode errorCode, ThrowingCallable callable) {
		assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
				exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
	}

}
