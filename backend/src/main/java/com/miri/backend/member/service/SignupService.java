package com.miri.backend.member.service;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.EmailPolicy;
import com.miri.backend.member.domain.LocalCredential;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.domain.NicknamePolicy;
import com.miri.backend.member.domain.PasswordPolicy;
import com.miri.backend.member.repository.LocalCredentialRepository;
import com.miri.backend.member.repository.MemberRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class SignupService {

	private final MemberRepository memberRepository;

	private final LocalCredentialRepository localCredentialRepository;

	private final PasswordEncoder passwordEncoder;

	private final TransactionTemplate transactionTemplate;

	public Member signup(String email, String rawPassword, String nickname) {
		String normalizedEmail = EmailPolicy.normalize(email);
		PasswordPolicy.validate(rawPassword);
		String normalizedNickname = NicknamePolicy.normalize(nickname);

		rejectDuplicates(normalizedEmail, normalizedNickname);
		// 느린 해싱 동안 DB 커넥션과 잠금을 점유하지 않도록 트랜잭션 밖에서 수행한다.
		String passwordHash = passwordEncoder.encode(rawPassword);

		// 커밋 시점의 예외까지 변환하기 위해 트랜잭션 밖에서 처리한다.
		try {
			return saveWithRetry(normalizedEmail, normalizedNickname, passwordHash);
		}
		catch (DataIntegrityViolationException exception) {
			throw translate(exception);
		}
	}

	// 안내용 확인이다. 동시 가입은 DB UNIQUE가 막는다.
	private void rejectDuplicates(String email, String nickname) {
		if (memberRepository.existsByEmail(email)) {
			throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
		}
		if (memberRepository.existsByNickname(nickname)) {
			throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
		}
	}

	private Member saveWithRetry(String email, String nickname, String passwordHash) {
		try {
			return saveInTransaction(email, nickname, passwordHash);
		}
		catch (CannotAcquireLockException firstFailure) {
			// 앞의 트랜잭션은 롤백되었으므로 새 트랜잭션에서 한 번만 다시 시도한다.
			try {
				return saveInTransaction(email, nickname, passwordHash);
			}
			catch (CannotAcquireLockException secondFailure) {
				throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE, secondFailure);
			}
		}
	}

	private Member saveInTransaction(String email, String nickname, String passwordHash) {
		return transactionTemplate.execute(status -> {
			Member member = memberRepository.save(Member.create(email, nickname));
			localCredentialRepository.save(LocalCredential.create(member, passwordHash));
			return member;
		});
	}

	private static RuntimeException translate(DataIntegrityViolationException exception) {
		if (exception.getCause() instanceof ConstraintViolationException cause
				&& cause.getKind() == ConstraintKind.UNIQUE && cause.getConstraintName() != null) {
			// MySQL은 UNIQUE 제약 이름에 테이블 이름을 붙인다.
			switch (cause.getConstraintName()) {
				case "member.uk_member_email":
					return new BusinessException(ErrorCode.DUPLICATE_EMAIL, exception);
				case "member.uk_member_nickname":
					return new BusinessException(ErrorCode.DUPLICATE_NICKNAME, exception);
				default:
			}
		}
		return exception;
	}

}
