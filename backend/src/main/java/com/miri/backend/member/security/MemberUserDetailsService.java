package com.miri.backend.member.security;

import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.member.domain.EmailPolicy;
import com.miri.backend.member.domain.LocalCredential;
import com.miri.backend.member.repository.LocalCredentialRepository;

import lombok.RequiredArgsConstructor;

@RequiredArgsConstructor
class MemberUserDetailsService implements UserDetailsService {

	private final LocalCredentialRepository localCredentialRepository;

	/**
	 * 비밀번호 비교에만 사용하는 정보를 반환한다. 인증에 성공하면 MemberPrincipal로 바꾼다.
	 */
	@Override
	public UserDetails loadUserByUsername(String email) {
		LocalCredential credential = localCredentialRepository.findByMemberEmail(normalize(email))
				.orElseThrow(() -> new UsernameNotFoundException("Local credential not found"));
		return User.withUsername(credential.getMemberId().toString())
				.password(credential.getPasswordHash())
				.roles("USER")
				.build();
	}

	// 잘못된 형식도 존재하지 않는 회원과 같게 처리한다.
	private static String normalize(String email) {
		try {
			return EmailPolicy.normalize(email);
		}
		catch (BusinessException exception) {
			throw new UsernameNotFoundException("Invalid email", exception);
		}
	}

}
