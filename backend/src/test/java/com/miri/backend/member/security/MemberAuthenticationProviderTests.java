package com.miri.backend.member.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import com.miri.backend.global.security.LoginLimitExceededException;
import com.miri.backend.global.security.LoginRequestDetails;
import com.miri.backend.global.security.MemberPrincipal;
import com.miri.backend.member.domain.LocalCredential;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.LocalCredentialRepository;

class MemberAuthenticationProviderTests {

	private static final String EMAIL = "kim@example.com";

	private static final String PASSWORD = "correct-password";

	private static final String CLIENT_IP = "10.0.0.1";

	private static final String HASH = "{bcrypt}stored-hash";

	private final LocalCredentialRepository localCredentialRepository = mock(LocalCredentialRepository.class);

	private final PasswordEncoder passwordEncoder = mock(PasswordEncoder.class);

	private final LoginAttemptLimiter loginAttemptLimiter = new LoginAttemptLimiter(Clock.systemUTC());

	private final MemberAuthenticationProvider provider = new MemberAuthenticationProvider(localCredentialRepository,
			passwordEncoder, loginAttemptLimiter);

	@Test
	void authenticatesAsMemberPrincipalWithUserRole() {
		given(localCredentialRepository.findByMemberEmail(EMAIL)).willReturn(Optional.of(credential()));
		given(passwordEncoder.matches(PASSWORD, HASH)).willReturn(true);

		Authentication authentication = authenticate(" Kim@Example.com ", PASSWORD);

		assertThat(authentication.isAuthenticated()).isTrue();
		assertThat(authentication.getPrincipal()).isEqualTo(new MemberPrincipal(1L));
		assertThat(authentication.getAuthorities()).extracting(GrantedAuthority::getAuthority).contains("ROLE_USER");
	}

	@ParameterizedTest
	@ValueSource(strings = { "lee@example.com", "invalid", "", "김@example.com" })
	void comparesPasswordEvenIfCredentialIsNotFound(String email) {
		given(localCredentialRepository.findByMemberEmail(anyString())).willReturn(Optional.empty());
		given(passwordEncoder.encode(any())).willReturn("{bcrypt}dummy-hash");

		assertThatThrownBy(() -> authenticate(email, PASSWORD)).isExactlyInstanceOf(BadCredentialsException.class);

		// 존재하는 회원과 걸리는 시간이 비슷하도록 해시 비교를 한 번 수행한다.
		verify(passwordEncoder, times(1)).matches(PASSWORD, "{bcrypt}dummy-hash");
	}

	@Test
	void rejectsPasswordOver72BytesBeforeLookupAndComparison() {
		assertThatThrownBy(() -> authenticate(EMAIL, "가".repeat(24) + "a"))
				.isExactlyInstanceOf(BadCredentialsException.class);

		// 회원 존재 여부와 관계없이 같은 경로로 거부한다.
		verifyNoInteractions(localCredentialRepository);
		verify(passwordEncoder, never()).matches(any(), any());
	}

	@Test
	void comparesPasswordOfExactly72BytesWithoutModification() {
		String password = " " + "가".repeat(23) + "a ";
		given(localCredentialRepository.findByMemberEmail(EMAIL)).willReturn(Optional.of(credential()));
		given(passwordEncoder.matches(password, HASH)).willReturn(true);

		assertThat(authenticate(EMAIL, password).isAuthenticated()).isTrue();
	}

	@Test
	void distinguishesSystemFailureFromInvalidCredentials() {
		given(localCredentialRepository.findByMemberEmail(EMAIL))
				.willThrow(new DataAccessResourceFailureException("connection refused"));

		assertThatThrownBy(() -> authenticate(EMAIL, PASSWORD))
				.isInstanceOf(InternalAuthenticationServiceException.class);
	}

	@Test
	void doesNotLookUpOrComparePasswordWhenLimited() {
		for (int i = 0; i < 5; i++) {
			loginAttemptLimiter.reserve(EMAIL, CLIENT_IP).fail();
		}

		assertThatThrownBy(() -> authenticate(" KIM@example.com", PASSWORD))
				.isInstanceOf(LoginLimitExceededException.class);

		verifyNoInteractions(localCredentialRepository, passwordEncoder);
	}

	@Test
	void countsPasswordOver72BytesAsFailure() {
		for (int i = 0; i < 5; i++) {
			assertThatThrownBy(() -> authenticate(EMAIL, "a".repeat(73))).isInstanceOf(BadCredentialsException.class);
		}

		assertThatThrownBy(() -> authenticate(EMAIL, PASSWORD)).isInstanceOf(LoginLimitExceededException.class);
	}

	@Test
	void countsInvalidEmailTowardIpLimit() {
		given(passwordEncoder.encode(any())).willReturn("{bcrypt}dummy-hash");
		for (int i = 0; i < 100; i++) {
			String email = "invalid" + i;
			assertThatThrownBy(() -> authenticate(email, PASSWORD)).isInstanceOf(BadCredentialsException.class);
		}

		assertThatThrownBy(() -> authenticate(EMAIL, PASSWORD)).isInstanceOf(LoginLimitExceededException.class);
	}

	@Test
	void doesNotCountSystemFailure() {
		given(localCredentialRepository.findByMemberEmail(EMAIL))
				.willThrow(new DataAccessResourceFailureException("connection refused"));

		for (int i = 0; i < 10; i++) {
			assertThatThrownBy(() -> authenticate(EMAIL, PASSWORD))
					.isInstanceOf(InternalAuthenticationServiceException.class);
		}
	}

	@Test
	void doesNotLeaveClientIpInAuthentication() {
		given(localCredentialRepository.findByMemberEmail(EMAIL)).willReturn(Optional.of(credential()));
		given(passwordEncoder.matches(PASSWORD, HASH)).willReturn(true);
		UsernamePasswordAuthenticationToken request = UsernamePasswordAuthenticationToken.unauthenticated(EMAIL, PASSWORD);
		request.setDetails(new LoginRequestDetails(CLIENT_IP, EMAIL));

		Authentication result = provider.authenticate(request);

		// ProviderManager는 결과의 details가 비어 있으면 요청의 details를 복사한다.
		assertThat(request.getDetails()).isNull();
		assertThat(result.getDetails()).isNull();
	}

	@ParameterizedTest
	@ValueSource(strings = { "\u0000kim@example.com", "kim@example.com\u0001", "\u001Bkim@example.com",
			"\u001Ckim@example.com", "kim@example.com\u001F", "\tkim@example.com", "kim@example.com\u007F" })
	void rejectsEmailWithControlCharactersRemovedByFormLogin(String email) {
		given(localCredentialRepository.findByMemberEmail(EMAIL)).willReturn(Optional.of(credential()));
		given(passwordEncoder.matches(PASSWORD, HASH)).willReturn(true);
		given(passwordEncoder.encode(any())).willReturn("{bcrypt}dummy-hash");

		assertThatThrownBy(() -> authenticate(email, PASSWORD)).isExactlyInstanceOf(BadCredentialsException.class);
	}

	@Test
	void countsEmailWithControlCharactersTowardIpLimit() {
		given(passwordEncoder.encode(any())).willReturn("{bcrypt}dummy-hash");
		for (int i = 0; i < 100; i++) {
			assertThatThrownBy(() -> authenticate("\u0000" + EMAIL, PASSWORD))
					.isInstanceOf(BadCredentialsException.class);
		}

		assertThatThrownBy(() -> authenticate("lee@example.com", PASSWORD))
				.isInstanceOf(LoginLimitExceededException.class);
	}

	// Form Login은 요청의 이메일을 trim()하여 인증 요청을 만든다.
	private Authentication authenticate(String email, String password) {
		UsernamePasswordAuthenticationToken token = UsernamePasswordAuthenticationToken.unauthenticated(email.trim(),
				password);
		token.setDetails(new LoginRequestDetails(CLIENT_IP, email));
		return provider.authenticate(token);
	}

	private static LocalCredential credential() {
		LocalCredential credential = LocalCredential.create(Member.create(EMAIL, "kim"), HASH);
		// 저장 시 @MapsId가 채우는 값이다.
		ReflectionTestUtils.setField(credential, "memberId", 1L);
		return credential;
	}

}
