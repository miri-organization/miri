package com.miri.backend.activity;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.participation.dto.OrderRequest;
import com.miri.backend.participation.service.ParticipationService;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.dto.PurchaseAmountsRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.RecruitmentLockSupport;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.dto.ExpectedReturnRequest;
import com.miri.backend.recruitment.dto.NoticeRequest;
import com.miri.backend.recruitment.dto.RecruitmentRequest;
import com.miri.backend.recruitment.repository.RecruitmentRepository;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 공지와 복귀 시각 변경이 모집글 행 잠금으로 직렬화되는지 확인한다(공지·내 활동 정책 5장). 두 잠금 획득 순서를
 * {@link RecruitmentLockSupport#runInLockOrder}로 고정해 양쪽을 재현하고, 잠금 대기 중 시각 경과는 잠금 뒤의 시각으로 판정하는지 본다.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
class NoticeAndReturnConcurrencyTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final OffsetDateTime DEADLINE = OffsetDateTime.parse("2026-12-01T14:30:00+09:00");

	private static final SharedClock CLOCK = new SharedClock();

	@TestBean
	private Clock clock;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private ParticipationService participationService;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentRepository recruitmentRepository;

	@Autowired
	private PlatformTransactionManager transactionManager;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MySQLContainer mysql;

	private final ExecutorService executor = Executors.newFixedThreadPool(4);

	private RecruitmentFixture fixture;

	private long hostId;

	private long leeId;

	private long recruitmentId;

	static Clock clock() {
		return CLOCK;
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbcTemplate);
		hostId = fixture.member("host@example.com", "host");
		leeId = fixture.member("lee@example.com", "lee");
		OrderTestData.catalog(jdbcTemplate);
		recruitmentId = recruitmentService.create(hostId, new RecruitmentRequest("제목", OrderTestData.CAFE, "장소",
				DEADLINE, DEADLINE.plusMinutes(30), 6)).recruitmentId();
		participationService.replaceMyOrder(leeId, recruitmentId,
				new OrderRequest(List.of(new OrderRequest.Item(101L, List.of(), 1))));
	}

	@AfterEach
	void cleanUp() throws InterruptedException {
		executor.shutdownNow();
		assertThat(executor.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
		fixture.deleteAll();
	}

	// 공지가 먼저면 둘 다 성공하고 공지가 남는다. 완료가 먼저면 공지는 409이고 공지가 없다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesNoticeAndComplete(boolean noticeFirst) throws Exception {
		readyToComplete();

		List<Optional<ErrorCode>> results = race(noticeFirst,
				() -> recruitmentService.updateNotice(hostId, recruitmentId, new NoticeRequest("2층 로비")),
				() -> purchaseService.complete(hostId, recruitmentId));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("COMPLETED");
		assertThat(results.get(0)).isEqualTo(noticeFirst ? Optional.empty() : Optional.of(ErrorCode.RECRUITMENT_ENDED));
		assertThat(jdbcTemplate.queryForObject("SELECT notice_body FROM recruitment WHERE id = ?", String.class,
				recruitmentId)).isEqualTo(noticeFirst ? "2층 로비" : null);
	}

	// 변경이 먼저면 둘 다 성공하고 바뀐 복귀 시각이 남는다. 취소가 먼저면 변경은 409다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void serializesReturnChangeAndCancel(boolean changeFirst) throws Exception {
		recruitmentService.close(hostId, recruitmentId);

		List<Optional<ErrorCode>> results = race(changeFirst,
				() -> recruitmentService.changeExpectedReturn(hostId, recruitmentId, returnAt("2026-12-01T15:10:00+09:00")),
				() -> recruitmentService.cancel(hostId, recruitmentId, new CancelRequest("휴무")));

		assertThat(results.get(1)).isEmpty();
		assertThat(status()).isEqualTo("CANCELLED");
		assertThat(results.get(0)).isEqualTo(changeFirst ? Optional.empty() : Optional.of(ErrorCode.RECRUITMENT_ENDED));
		assertThat(returnAtInDb()).isEqualTo(changeFirst ? "2026-12-01 06:10:00.000000" : "2026-12-01 06:00:00.000000");
	}

	// 전체 수정이 마감을 05:30Z에서 06:20Z로 늦춘다. 복귀 06:10Z는 원래 마감에서는 유효하지만 늦춘 마감보다 이르다.
	// 변경이 먼저면 둘 다 성공하고 수정의 값이 남는다. 수정이 먼저면 후행 변경은 최신 마감으로 판정해 400이다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void rejectsTrailingReturnChangeInvalidAfterDeadlineExtension(boolean changeFirst) throws Exception {
		List<Optional<ErrorCode>> results = race(changeFirst,
				() -> recruitmentService.changeExpectedReturn(hostId, recruitmentId, returnAt("2026-12-01T15:10:00+09:00")),
				() -> recruitmentService.update(hostId, recruitmentId, extendDeadline()));

		assertThat(results.get(1)).isEmpty();
		assertThat(results.get(0))
				.isEqualTo(changeFirst ? Optional.empty() : Optional.of(ErrorCode.INVALID_EXPECTED_RETURN));
		assertThat(deadlineInDb()).isEqualTo("2026-12-01 06:20:00.000000");
		assertThat(returnAtInDb()).isEqualTo("2026-12-01 06:50:00.000000");
	}

	// 후행 요청이 최신 상태에서도 유효하면 둘 다 성공하고, 뒤의 요청이 최종값이다.
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void appliesReturnChangeAndOpenUpdateInLockOrder(boolean changeFirst) throws Exception {
		List<Optional<ErrorCode>> results = race(changeFirst,
				() -> recruitmentService.changeExpectedReturn(hostId, recruitmentId, returnAt("2026-12-01T16:30:00+09:00")),
				() -> recruitmentService.update(hostId, recruitmentId, extendDeadline()));

		assertThat(results).containsExactly(Optional.empty(), Optional.empty());
		assertThat(deadlineInDb()).isEqualTo("2026-12-01 06:20:00.000000");
		assertThat(returnAtInDb()).isEqualTo(changeFirst ? "2026-12-01 06:50:00.000000" : "2026-12-01 07:30:00.000000");
	}

	// 잠금을 기다리는 동안 마감 시각이 지나면 잠금 뒤의 시각으로 마감 이후 규칙을 쓴다.
	// OPEN 규칙으로는 유효한 값(마감 + 1분)이 잠금 뒤에는 현재 시각 이전이라 거부된다.
	@Test
	void judgesReturnChangeByTimeAfterAcquiringLock() throws Exception {
		assertRejectedAfterLock(() -> recruitmentService.changeExpectedReturn(hostId, recruitmentId,
				returnAt("2026-12-01T14:31:00+09:00")), DEADLINE.toInstant().plus(Duration.ofMinutes(2)),
				ErrorCode.INVALID_EXPECTED_RETURN);
		assertThat(returnAtInDb()).isEqualTo("2026-12-01 06:00:00.000000");
	}

	// 잠금을 기다리는 동안 변경 기한(실제 마감 + 24시간)이 지나면 거부한다.
	@Test
	void rejectsReturnChangeWhenWindowPassesWhileWaiting() throws Exception {
		recruitmentService.close(hostId, recruitmentId);

		assertRejectedAfterLock(() -> recruitmentService.changeExpectedReturn(hostId, recruitmentId,
				returnAt("2026-12-02T13:30:00+09:00")), NOW.plus(Duration.ofHours(24)), ErrorCode.INVALID_EXPECTED_RETURN);
		assertThat(returnAtInDb()).isEqualTo("2026-12-01 06:00:00.000000");
	}

	private void assertRejectedAfterLock(Callable<?> call, Instant timeAfterLock, ErrorCode expected) throws Exception {
		RecruitmentLockSupport.HeldLock held = RecruitmentLockSupport.holdLock(executor,
				new TransactionTemplate(transactionManager), recruitmentRepository, recruitmentId);
		RecruitmentLockSupport.TrackedRequest<?> waiting = RecruitmentLockSupport.submitTracked(executor,
				new TransactionTemplate(transactionManager), call);
		RecruitmentLockSupport.awaitLockWait(mysql, waiting, recruitmentId);

		CLOCK.set(timeAfterLock);
		held.release();

		assertThatThrownBy(() -> waiting.get(30, TimeUnit.SECONDS)).isInstanceOf(ExecutionException.class).cause()
				.isInstanceOf(BusinessException.class).extracting("errorCode").isEqualTo(expected);
	}

	private void readyToComplete() {
		recruitmentService.close(hostId, recruitmentId);
		purchaseService.start(hostId, recruitmentId);
		purchaseService.applyAll(hostId, recruitmentId, new ApplyAllRequest(false));
		long participation = jdbcTemplate.queryForObject("SELECT id FROM participation WHERE member_id = ?", Long.class,
				leeId);
		purchaseService.saveAmounts(hostId, recruitmentId,
				new PurchaseAmountsRequest(List.of(new PurchaseAmountsRequest.Item(participation, 3000))));
		purchaseService.confirm(hostId, recruitmentId);
	}

	/** 왼쪽·오른쪽 요청의 결과를 그 순서로 돌려준다. leftFirst가 잠금 획득 순서를 정한다. */
	private List<Optional<ErrorCode>> race(boolean leftFirst, Callable<?> left, Callable<?> right) throws Exception {
		Callable<Optional<ErrorCode>> leftAttempt = () -> attempt(left);
		Callable<Optional<ErrorCode>> rightAttempt = () -> attempt(right);
		TransactionTemplate transactionTemplate = new TransactionTemplate(transactionManager);
		if (leftFirst) {
			return RecruitmentLockSupport.runInLockOrder(executor, transactionTemplate, mysql, recruitmentId, leftAttempt,
					rightAttempt);
		}
		List<Optional<ErrorCode>> reversed = RecruitmentLockSupport.runInLockOrder(executor, transactionTemplate, mysql,
				recruitmentId, rightAttempt, leftAttempt);
		return List.of(reversed.get(1), reversed.get(0));
	}

	private static Optional<ErrorCode> attempt(Callable<?> call) throws Exception {
		try {
			call.call();
			return Optional.empty();
		}
		catch (BusinessException exception) {
			return Optional.of(exception.getErrorCode());
		}
	}

	private static ExpectedReturnRequest returnAt(String time) {
		return new ExpectedReturnRequest(OffsetDateTime.parse(time));
	}

	private String status() {
		return jdbcTemplate.queryForObject("SELECT status FROM recruitment WHERE id = ?", String.class, recruitmentId);
	}

	/** 마감 06:20Z, 복귀 06:50Z로 바꾸는 OPEN 전체 수정. 마감을 늦추므로 참여자가 있어도 된다. */
	private static RecruitmentRequest extendDeadline() {
		return new RecruitmentRequest("제목", OrderTestData.CAFE, "장소", OffsetDateTime.parse("2026-12-01T15:20:00+09:00"),
				OffsetDateTime.parse("2026-12-01T15:50:00+09:00"), 6);
	}

	private String deadlineInDb() {
		return jdbcTemplate.queryForObject("SELECT CAST(deadline_at AS CHAR) FROM recruitment WHERE id = ?", String.class,
				recruitmentId);
	}

	private String returnAtInDb() {
		return jdbcTemplate.queryForObject("SELECT CAST(expected_return_at AS CHAR) FROM recruitment WHERE id = ?",
				String.class, recruitmentId);
	}

}
