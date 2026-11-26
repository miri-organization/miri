package com.miri.backend.member.domain;

import java.util.Locale;
import java.util.regex.Pattern;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

/**
 * 회원가입과 로그인이 같은 정규화를 사용하도록 한다.
 */
public final class EmailPolicy {

	private static final int MAX_LENGTH = 254;

	private static final Pattern ASCII_CONTROL = Pattern.compile("[\\x00-\\x1F\\x7F]");

	private static final Pattern PRINTABLE_ASCII = Pattern.compile("[\\x21-\\x7E]+");

	private static final String LOCAL_WORD = "[a-z0-9!#$%&'*+/=?^_`{|}~-]+";

	private static final String DOMAIN_LABEL = "[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?";

	private static final Pattern FORMAT = Pattern.compile("(?=.{1,64}@)" + LOCAL_WORD + "(?:\\." + LOCAL_WORD + ")*@"
			+ DOMAIN_LABEL + "(?:\\." + DOMAIN_LABEL + ")+");

	private EmailPolicy() {
	}

	public static String normalize(String email) {
		// strip()은 탭, 줄바꿈과 U+001C~U+001F도 공백으로 보고 지우므로, 지우기 전에 제어 문자를 거부한다.
		if (ASCII_CONTROL.matcher(email).find()) {
			throw new BusinessException(ErrorCode.INVALID_EMAIL);
		}
		String stripped = email.strip();
		// 소문자로 바꾸면 ASCII가 되는 문자가 있으므로 ASCII를 먼저 검사한다.
		if (stripped.length() > MAX_LENGTH || !PRINTABLE_ASCII.matcher(stripped).matches()) {
			throw new BusinessException(ErrorCode.INVALID_EMAIL);
		}
		String normalized = stripped.toLowerCase(Locale.ROOT);
		if (!FORMAT.matcher(normalized).matches()) {
			throw new BusinessException(ErrorCode.INVALID_EMAIL);
		}
		return normalized;
	}

}
