package com.miri.backend.member.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.member.domain.Member;
import com.miri.backend.member.repository.MemberRepository;

// 커밋 시점의 변경 감지와 제약조건을 확인하므로 @Transactional을 사용하지 않는다.
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MemberServiceTests {

	@Autowired
	private MemberService memberService;

	@Autowired
	private MemberRepository memberRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	private Member kim;

	@BeforeEach
	void setUp() {
		kim = memberRepository.save(Member.create("kim@example.com", "kim"));
	}

	@AfterEach
	void cleanUp() {
		memberRepository.deleteAllInBatch();
	}

	@Test
	void readsLatestMember() {
		jdbcTemplate.update("update member set nickname = 'changed' where id = ?", kim.getId());

		assertThat(memberService.getMember(kim.getId()).getNickname()).isEqualTo("changed");
	}

	@Test
	void changesNicknameByDirtyCheckingWithoutSave() {
		MemberRepository repository = mock(MemberRepository.class, delegatesTo(memberRepository));
		LocalDateTime before = updatedAt();

		Member changed = service(repository, new TransactionTemplate(transactionManager)).changeNickname(kim.getId(),
				"NewKim");

		assertThat(changed.getNickname()).isEqualTo("NewKim");
		assertThat(storedNickname(kim)).isEqualTo("NewKim");
		assertThat(updatedAt()).isAfter(before);
		verify(repository, never()).save(any());
		verify(repository, never()).saveAndFlush(any());
	}

	@Test
	void doesNotUpdateWhenNicknameIsSame() {
		LocalDateTime before = updatedAt();

		memberService.changeNickname(kim.getId(), "kim");

		assertThat(storedNickname(kim)).isEqualTo("kim");
		assertThat(updatedAt()).isEqualTo(before);
	}

	@Test
	void changesOnlyCaseOfOwnNickname() {
		memberService.changeNickname(kim.getId(), "KIM");

		assertThat(storedNickname(kim)).isEqualTo("KIM");
	}

	@Test
	void storesNormalizedNickname() {
		memberService.changeNickname(kim.getId(), "한글");

		assertThat(storedNickname(kim)).isEqualTo("한글");
	}

	@Test
	void rejectsInvalidNickname() {
		assertError(ErrorCode.INVALID_NICKNAME, () -> memberService.changeNickname(kim.getId(), "k!"));

		assertThat(storedNickname(kim)).isEqualTo("kim");
	}

	@Test
	void rejectsNicknameOfAnotherMemberIgnoringCase() {
		memberRepository.save(Member.create("lee@example.com", "lee"));

		assertError(ErrorCode.DUPLICATE_NICKNAME, () -> memberService.changeNickname(kim.getId(), "LEE"));

		assertThat(storedNickname(kim)).isEqualTo("kim");
	}

	@Test
	void allowsOnlyOneMemberOnConcurrentChangeToSameNickname() throws Exception {
		List<Member> members = new ArrayList<>(List.of(kim));
		for (int i = 1; i < 5; i++) {
			members.add(memberRepository.save(Member.create("member" + i + "@example.com", "member" + i)));
		}

		List<ErrorCode> results = changeConcurrently(members, List.of("target", "Target", "TARGET", "tarGet", "targeT"));

		assertThat(results).containsOnlyOnce((ErrorCode) null);
		assertThat(results).filteredOn(result -> result != null).hasSize(4).containsOnly(ErrorCode.DUPLICATE_NICKNAME);
		assertThat(jdbcTemplate.queryForObject("select count(*) from member where nickname = 'target'", Integer.class))
				.isEqualTo(1);
	}

	@Test
	void doesNotTranslateOtherIntegrityViolation() {
		TransactionTemplate failing = new TransactionTemplate(transactionManager) {
			@Override
			public <T> T execute(TransactionCallback<T> action) {
				throw new DataIntegrityViolationException("other");
			}
		};

		assertThatThrownBy(() -> service(memberRepository, failing).changeNickname(kim.getId(), "NewKim"))
				.isExactlyInstanceOf(DataIntegrityViolationException.class);
	}

	// 모든 요청이 사전 중복 확인을 통과한 뒤 커밋하도록 하여, DB 제약조건만으로 막히는 상황을 만든다.
	private List<ErrorCode> changeConcurrently(List<Member> members, List<String> nicknames) throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(members.size());
		MemberRepository repository = mock(MemberRepository.class, delegatesTo(memberRepository));
		doAnswer(invocation -> {
			boolean exists = memberRepository.existsByNicknameAndIdNot(invocation.getArgument(0),
					invocation.getArgument(1));
			barrier.await(20, TimeUnit.SECONDS);
			return exists;
		}).when(repository).existsByNicknameAndIdNot(any(), any());
		MemberService service = service(repository, new TransactionTemplate(transactionManager));

		ExecutorService executor = Executors.newFixedThreadPool(members.size());
		try {
			List<Callable<ErrorCode>> tasks = new ArrayList<>();
			for (int i = 0; i < members.size(); i++) {
				Long memberId = members.get(i).getId();
				String nickname = nicknames.get(i);
				tasks.add(() -> result(service, memberId, nickname));
			}
			List<ErrorCode> results = new ArrayList<>();
			for (Future<ErrorCode> future : executor.invokeAll(tasks)) {
				results.add(future.get());
			}
			return results;
		}
		finally {
			executor.shutdownNow();
		}
	}

	/** 성공하면 null, 실패하면 오류 코드를 반환한다. */
	private static ErrorCode result(MemberService service, Long memberId, String nickname) {
		try {
			service.changeNickname(memberId, nickname);
			return null;
		}
		catch (BusinessException exception) {
			return exception.getErrorCode();
		}
	}

	private static MemberService service(MemberRepository repository, TransactionTemplate transactions) {
		return new MemberService(repository, transactions);
	}

	private String storedNickname(Member member) {
		return jdbcTemplate.queryForObject("select nickname from member where id = ?", String.class, member.getId());
	}

	private LocalDateTime updatedAt() {
		return jdbcTemplate.queryForObject("select updated_at from member where id = ?", LocalDateTime.class,
				kim.getId());
	}

	private static void assertError(ErrorCode errorCode, ThrowingCallable callable) {
		assertThatThrownBy(callable).isInstanceOfSatisfying(BusinessException.class,
				exception -> assertThat(exception.getErrorCode()).isEqualTo(errorCode));
	}

}
