package com.miri.backend.member.domain;

import java.nio.charset.StandardCharsets;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

public final class PasswordPolicy {

	private static final int MIN_CODE_POINTS = 8;

	private static final int MAX_CODE_POINTS = 64;

	private static final int MAX_BYTES = 72;

	private PasswordPolicy() {
	}

	public static void validate(String rawPassword) {
		int codePoints = rawPassword.codePointCount(0, rawPassword.length());
		if (codePoints < MIN_CODE_POINTS || codePoints > MAX_CODE_POINTS
				|| exceedsMaxBytes(rawPassword)) {
			throw new BusinessException(ErrorCode.INVALID_PASSWORD);
		}
	}

	public static boolean exceedsMaxBytes(String rawPassword) {
		return rawPassword.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES;
	}

}
