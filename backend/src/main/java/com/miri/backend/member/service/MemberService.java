package com.miri.backend.member.service;

import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.domain.NicknamePolicy;
import com.miri.backend.member.repository.MemberRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class MemberService {

	private final MemberRepository memberRepository;

	private final TransactionTemplate transactionTemplate;

	@Transactional(readOnly = true)
	public Member getMember(Long memberId) {
		return findMember(memberId);
	}

	public Member changeNickname(Long memberId, String nickname) {
		String normalizedNickname = NicknamePolicy.normalize(nickname);
		// UPDATE는 커밋할 때 실행되므로 트랜잭션 밖에서 변환한다.
		try {
			return changeInTransaction(memberId, normalizedNickname);
		}
		catch (DataIntegrityViolationException exception) {
			if (isDuplicateNickname(exception)) {
				throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME, exception);
			}
			throw exception;
		}
	}

	private Member changeInTransaction(Long memberId, String nickname) {
		return transactionTemplate.execute(status -> {
			// 안내용 확인이다. 동시 변경은 DB UNIQUE가 막는다.
			if (memberRepository.existsByNicknameAndIdNot(nickname, memberId)) {
				throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
			}
			Member member = findMember(memberId);
			member.changeNickname(nickname);
			return member;
		});
	}

	private static boolean isDuplicateNickname(DataIntegrityViolationException exception) {
		return exception.getCause() instanceof ConstraintViolationException cause
				&& cause.getKind() == ConstraintKind.UNIQUE
				&& "member.uk_member_nickname".equals(cause.getConstraintName());
	}

	// 탈퇴 기능이 없으므로 로그인한 회원은 항상 존재한다.
	private Member findMember(Long memberId) {
		return memberRepository.findById(memberId)
				.orElseThrow(() -> new IllegalStateException("Authenticated member does not exist"));
	}

}
