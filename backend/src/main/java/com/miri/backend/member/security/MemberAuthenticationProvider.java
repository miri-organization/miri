package com.miri.backend.member.security;

import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.security.LoginRequestDetails;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.member.domain.EmailPolicy;
import com.miri.backend.member.domain.PasswordPolicy;
import com.miri.backend.member.repository.LocalCredentialRepository;

@Component
public class MemberAuthenticationProvider extends DaoAuthenticationProvider {

	private final LoginAttemptLimiter loginAttemptLimiter;

	// UserDetailsService를 별도 Bean으로 등록하면 Spring Security가 중복 설정으로 경고하므로 직접 생성한다.
	MemberAuthenticationProvider(LocalCredentialRepository localCredentialRepository, PasswordEncoder passwordEncoder,
			LoginAttemptLimiter loginAttemptLimiter) {
		super(new MemberUserDetailsService(localCredentialRepository));
		setPasswordEncoder(passwordEncoder);
		this.loginAttemptLimiter = loginAttemptLimiter;
	}

	// 조회와 해시 비교보다 먼저 시도를 예약하고, 인증 결과에 따라 예약을 처리한다.
	@Override
	public Authentication authenticate(Authentication authentication) {
		LoginRequestDetails details = takeDetails(authentication);
		// Form Login은 이메일 앞뒤의 제어 문자까지 trim()하므로, 가입과 같은 검증을 받도록 원래 값으로 인증한다.
		String email = Objects.requireNonNullElse(details.email(), "");
		LoginAttemptLimiter.Attempt attempt = loginAttemptLimiter.reserve(normalizeEmail(email), details.clientIp());
		try {
			Authentication result = authenticateWithinMaxBytes(
					UsernamePasswordAuthenticationToken.unauthenticated(email, authentication.getCredentials()));
			attempt.succeed();
			return result;
		}
		catch (BadCredentialsException exception) {
			attempt.fail();
			throw exception;
		}
		finally {
			// DB 장애 등 로그인 실패가 아닌 예외의 예약을 되돌린다.
			attempt.release();
		}
	}

	// BCrypt는 72바이트까지만 비교한다. 회원 존재 여부가 드러나지 않도록 조회하기 전에 거부한다.
	private Authentication authenticateWithinMaxBytes(Authentication authentication) {
		if (authentication.getCredentials() instanceof String rawPassword
				&& PasswordPolicy.exceedsMaxBytes(rawPassword)) {
			throw new BadCredentialsException("Password exceeds the maximum length");
		}
		return super.authenticate(authentication);
	}

	// 해시를 가진 UserDetails 대신 회원 ID만 가진 인증 주체를 세션에 남긴다.
	@Override
	protected Authentication createSuccessAuthentication(Object principal, Authentication authentication,
			UserDetails user) {
		return super.createSuccessAuthentication(new MemberPrincipal(Long.valueOf(user.getUsername())), authentication,
				user);
	}

	// 형식이 잘못된 이메일은 IP 기준으로만 제한한다.
	private static @Nullable String normalizeEmail(String email) {
		try {
			return EmailPolicy.normalize(email);
		}
		catch (BusinessException exception) {
			return null;
		}
	}

	// ProviderManager가 요청의 details를 인증 결과로 복사하므로, 세션에 IP가 남지 않도록 요청에서 지운다.
	private static LoginRequestDetails takeDetails(Authentication authentication) {
		LoginRequestDetails details = (LoginRequestDetails) authentication.getDetails();
		((AbstractAuthenticationToken) authentication).setDetails(null);
		return details;
	}

}
