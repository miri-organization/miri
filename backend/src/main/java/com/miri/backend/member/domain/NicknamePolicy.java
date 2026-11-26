package com.miri.backend.member.domain;

import java.text.Normalizer;
import java.util.regex.Pattern;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;

public final class NicknamePolicy {

	// 허용 문자는 모두 char 하나로 표현되므로 정규식의 길이가 코드포인트 수와 같다.
	private static final Pattern FORMAT = Pattern.compile("[가-힣a-zA-Z0-9]{2,20}");

	private NicknamePolicy() {
	}

	public static String normalize(String nickname) {
		String normalized = Normalizer.normalize(nickname, Normalizer.Form.NFC);
		if (!FORMAT.matcher(normalized).matches()) {
			throw new BusinessException(ErrorCode.INVALID_NICKNAME);
		}
		return normalized;
	}

}
