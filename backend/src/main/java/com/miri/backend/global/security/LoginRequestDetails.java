package com.miri.backend.global.security;

import org.jspecify.annotations.Nullable;

/**
 * 로그인 실패 제한과 이메일 검증에만 사용하는 요청 정보다. 인증 결과와 세션에는 남기지 않는다.
 *
 * @param clientIp 서버가 인식한 접속 주소
 * @param email Form Login이 앞뒤를 trim()하기 전의 이메일
 */
public record LoginRequestDetails(String clientIp, @Nullable String email) {
}
