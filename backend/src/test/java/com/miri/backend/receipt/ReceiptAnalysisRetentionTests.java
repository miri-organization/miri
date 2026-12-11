package com.miri.backend.receipt;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.extraction;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ReceiptImageAnalyzer;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptAnalysis.AnalyzerMode;
import com.miri.backend.receipt.domain.ReceiptAnalysis.DispatchState;
import com.miri.backend.receipt.domain.ReceiptAnalysis.Status;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.service.ReceiptAnalysisDetailCleanup;
import com.miri.backend.receipt.service.ReceiptAnalysisRecorder;
import com.miri.backend.receipt.service.ReceiptAnalysisRetention;
import com.miri.backend.receipt.service.ReceiptAnalysisWorker;
import com.miri.backend.receipt.service.ReceiptImageCleanup;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;

/**
 * 분석기를 설정하지 않은 기본 배포에서의 만료·복구(독립 검증 P2-2)와 분석 상세 보관 만료 정리(NFR-17)를 Testcontainers
 * MySQL에서 확인한다. 이 컨텍스트에는 분석기 빈이 없다.
 */
// 묶음 크기 2: 실패 대상이 한 묶음을 채워도 뒤의 대상이 처리되는지 본다.
@SpringBootTest(properties = {"miri.receipt.cleanup-enabled=false", "miri.receipt.cleanup-batch-size=2"})
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class ReceiptAnalysisRetentionTests {

	private static final SharedClock CLOCK = new SharedClock();

	private static final Path STORAGE = tempDirectory();

	/** 실패 예외 메시지에 넣는 표식. 로그에 나오면 안 된다. */
	private static final String SENSITIVE = "원문표식-크로플-미구매사유";

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private org.springframework.beans.factory.ObjectProvider<ReceiptImageAnalyzer> analyzers;

	@Autowired
	private ReceiptAnalysisWorker worker;

	@Autowired
	private ReceiptAnalysisRecorder recorder;

	@Autowired
	private ReceiptAnalysisRepository analyses;

	@Autowired
	private ReceiptAnalysisRetention retention;

	@Autowired
	private ReceiptAnalysisDetailCleanup detailCleanup;

	@Autowired
	private ReceiptImageCleanup imageCleanup;

	@MockitoSpyBean
	private AnalysisDetailStore details;

	private RecruitmentFixture fixture;

	private ReceiptAnalysisTestData data;

	private MockMvc mvc;

	private long host;

	private long participant;

	static Clock clock() {
		return CLOCK;
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("miri.receipt.storage-root", STORAGE::toString);
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(ReceiptAnalysisTestData.NOW);
		fixture = new RecruitmentFixture(jdbc);
		data = new ReceiptAnalysisTestData(jdbc);
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		host = fixture.member("retention-host@example.com", "retentionhost");
		participant = fixture.member("retention-member@example.com", "retentionmember");
		OrderTestData.catalog(jdbc);
	}

	@AfterEach
	void cleanUp() {
		reset(details);
		data.deleteAll();
		fixture.deleteAll();
	}

	@AfterAll
	static void removeStorage() throws IOException {
		Files.deleteIfExists(STORAGE);
	}

	/** 담당자 크로플 1, 참여자 크로플 1. */
	private Scenario scenario() {
		long recruitment = data.purchasingRecruitment(host);
		long hostCroffle = data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		long memberCroffle = data.orderItem(data.participation(recruitment, participant), 101, "크로플", 1);
		return new Scenario(recruitment, data.receipt(recruitment), hostCroffle, memberCroffle);
	}

	private ReceiptAnalysis attempt(Scenario scenario, AnalyzerMode mode, Instant requestedAt) {
		return ReceiptAnalysis.pending(scenario.receiptId(), 1, UUID.randomUUID(), mode, 1, "receipt-v1",
				"matcher-v1", requestedAt);
	}

	/** 외부 분석기로 보낸 성공 시도를 만든다(전송 상태 SENT, 호출 1회 차감). */
	private long sentSuccess(Scenario scenario) {
		UUID token = UUID.randomUUID();
		ReceiptAnalysis analysis = attempt(scenario, AnalyzerMode.EXTERNAL, CLOCK.instant());
		analysis.claim(token, CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		analysis.reserveDispatch(CLOCK.instant());
		long id = analyses.save(analysis).getId();
		recorder.complete(id, token, new AnalysisOutcome.Success(
				extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2)), DeliveryEvidence.SENT));
		assertThat(analysis(id).getStatus()).isEqualTo(Status.SUCCEEDED);
		return id;
	}

	private long failed(Scenario scenario) {
		UUID token = UUID.randomUUID();
		ReceiptAnalysis analysis = attempt(scenario, AnalyzerMode.FAKE, CLOCK.instant());
		analysis.claim(token, CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		long id = analyses.save(analysis).getId();
		recorder.complete(id, token,
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT));
		return id;
	}

	private ReceiptAnalysis analysis(long id) {
		return analyses.findById(id).orElseThrow();
	}

	private long detailRows(long analysisId) {
		return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM comparison_item WHERE analysis_id = ?) "
				+ "+ (SELECT COUNT(*) FROM analysis_line WHERE analysis_id = ?)", Long.class, analysisId, analysisId);
	}

	private void aiConfirm(Scenario scenario, long analysisId) throws Exception {
		jdbc.update("UPDATE order_item SET actual_quantity = quantity WHERE id IN (?, ?)", scenario.hostCroffle(),
				scenario.memberCroffle());
		mvc.perform(post("/api/recruitments/" + scenario.recruitmentId() + "/purchase/confirm").with(asActor(host))
				.with(csrf().asHeader()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":1,\"analysisId\":" + analysisId
						+ ",\"comparisonVersion\":0,\"editVersion\":0}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.analysisUsage").value("USED"));
	}

	private Map<String, Object> attemptRow(long analysisId) {
		return jdbc.queryForMap("SELECT status, analyzer_mode, dispatch_state, dispatch_started_at, HEX(claim_token) AS claim_token, "
				+ "HEX(request_key) AS request_key, used_at, finished_at FROM receipt_analysis WHERE id = ?", analysisId);
	}

	private Map<String, Object> summary(Scenario scenario) {
		return jdbc.queryForMap("SELECT status, confirm_path, analysis_usage FROM recruitment WHERE id = ?",
				scenario.recruitmentId());
	}

	// 독립 검증 P2-2

	@Test
	void recoveryRunsWithoutAnAnalyzerButNewWorkIsNotStarted() {
		assertThat(analyzers.getIfAvailable()).isNull();
		Scenario waiting = scenario();
		Scenario running = scenario();
		Scenario fresh = scenario();
		long expiredPending = analyses.save(attempt(waiting, AnalyzerMode.FAKE, CLOCK.instant())).getId();
		ReceiptAnalysis claimed = attempt(running, AnalyzerMode.FAKE, CLOCK.instant());
		claimed.claim(UUID.randomUUID(), CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		long expiredLease = analyses.save(claimed).getId();

		CLOCK.advance(Duration.ofMinutes(10));
		long stillWaiting = analyses.save(attempt(fresh, AnalyzerMode.FAKE, CLOCK.instant())).getId();
		worker.poll();

		assertThat(analysis(expiredPending).getStatus()).isEqualTo(Status.FAILED);
		assertThat(analysis(expiredPending).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
		assertThat(analysis(expiredLease).getStatus()).isEqualTo(Status.FAILED);
		assertThat(analysis(expiredLease).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
		// 분석기가 없으므로 기한 안의 대기 작업은 실행하지 않고 둔다.
		assertThat(analysis(stillWaiting).getStatus()).isEqualTo(Status.PENDING);
		assertThat(worker.inFlightCount()).isZero();
	}

	// NFR-17

	@Test
	void purgesExpiredDetailAndKeepsAccountingAndConfirmSummary() throws Exception {
		Scenario scenario = scenario();
		long failedId = failed(scenario);
		long id = sentSuccess(scenario);
		aiConfirm(scenario, id);
		Map<String, Object> attemptBefore = attemptRow(id);
		Map<String, Object> failedBefore = attemptRow(failedId);
		Map<String, Object> summaryBefore = summary(scenario);
		long charged = analyses.countChargedExternal(scenario.receiptId());
		// 다른 모집의 상세는 기한 전이다.
		Scenario other = scenario();
		long kept = sentSuccess(other);
		jdbc.update("UPDATE receipt_image SET detail_expires_at = detail_expires_at + INTERVAL 1 DAY "
				+ "WHERE receipt_id = ?", other.receiptId());

		assertThat(detailCleanup.purgeDue()).isZero();
		assertThat(detailRows(id)).isPositive();

		CLOCK.advance(Duration.ofHours(2));
		Instant purgedAt = CLOCK.instant();
		assertThat(detailCleanup.purgeDue()).isEqualTo(1);

		assertThat(detailRows(id)).isZero();
		ReceiptAnalysis purged = analysis(id);
		assertThat(purged.getDetailPurgedAt()).isEqualTo(purgedAt);
		assertThat(purged.getCoverage()).isNull();
		assertThat(purged.getComparisonVersion()).isNull();
		assertThat(purged.getEditVersion()).isNull();
		assertThat(purged.hasDetail()).isFalse();
		assertThat(attemptRow(id)).isEqualTo(attemptBefore);
		assertThat(attemptRow(failedId)).isEqualTo(failedBefore);
		assertThat(summary(scenario)).isEqualTo(summaryBefore).containsEntry("analysis_usage", "USED");
		assertThat(analyses.countChargedExternal(scenario.receiptId())).isEqualTo(charged).isEqualTo(1);
		assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.SENT);
		assertThat(detailRows(kept)).isPositive();
		assertThat(analysis(kept).getDetailPurgedAt()).isNull();
		mvc.perform(get("/api/recruitments/" + scenario.recruitmentId() + "/participations/me")
				.with(asActor(participant))).andExpect(jsonPath("$.purchase.analysisUsage").value("USED"));

		// 다시 실행해도 지울 것이 없다. 직접 다시 불러도 표시 시각이 바뀌지 않는다.
		CLOCK.advance(Duration.ofMinutes(1));
		assertThat(detailCleanup.purgeDue()).isZero();
		assertThat(retention.purge(scenario.recruitmentId(), id, CLOCK.instant())).isFalse();
		assertThat(analysis(id).getDetailPurgedAt()).isEqualTo(purgedAt);

		// 이미지 파일·업로드 요청 키 정리와 함께 돌아도 이미지·시도 메타데이터는 남는다.
		imageCleanup.run();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM receipt_image WHERE receipt_id = ? "
				+ "AND upload_request_key IS NULL AND storage_key IS NULL", Long.class, scenario.receiptId()))
				.isEqualTo(1);
		assertThat(attemptRow(id)).isEqualTo(attemptBefore);
	}

	@Test
	void failedPurgeRollsBackTheWholeDeletion() {
		Scenario scenario = scenario();
		long id = sentSuccess(scenario);
		long rows = detailRows(id);
		CLOCK.advance(Duration.ofHours(2));
		doAnswer(invocation -> {
			invocation.callRealMethod();
			throw new IllegalStateException("삭제 후 실패 주입");
		}).when(details).deleteDetail(anyLong());

		assertThatThrownBy(() -> retention.purge(scenario.recruitmentId(), id, CLOCK.instant()))
				.isInstanceOf(RuntimeException.class).hasMessageContaining("삭제 후 실패 주입");

		assertThat(detailRows(id)).isEqualTo(rows);
		assertThat(analysis(id).getDetailPurgedAt()).isNull();
		assertThat(analysis(id).hasDetail()).isTrue();

		reset(details);
		assertThat(detailCleanup.purgeDue()).isEqualTo(1);
		assertThat(detailRows(id)).isZero();
	}

	@Test
	void concurrentPurgesDeleteOnce() throws Exception {
		Scenario scenario = scenario();
		long id = sentSuccess(scenario);
		CLOCK.advance(Duration.ofHours(2));
		Instant now = CLOCK.instant();

		List<Boolean> results = concurrently(() -> retention.purge(scenario.recruitmentId(), id, now),
				() -> retention.purge(scenario.recruitmentId(), id, now));

		assertThat(results).containsExactlyInAnyOrder(true, false);
		assertThat(detailRows(id)).isZero();
		assertThat(analysis(id).getDetailPurgedAt()).isEqualTo(now);
	}

	/** 독립 검증 P2: 한 대상의 삭제 실패가 다른 대상의 삭제를 막지 않고, 실패 대상은 다음 주기에 다시 시도한다. */
	@Test
	void failingTargetIsIsolatedAndRetriedNextCycle(CapturedOutput output) {
		Scenario first = scenario();
		Scenario second = scenario();
		Scenario third = scenario();
		long failing = sentSuccess(first);
		long next = sentSuccess(second);
		long last = sentSuccess(third);
		expireEarlier(first);
		long rows = detailRows(failing);
		failOn(List.of(failing));
		CLOCK.advance(Duration.ofHours(2));

		assertThat(detailCleanup.purgeDue()).isEqualTo(2);

		assertThat(detailRows(failing)).isEqualTo(rows);
		assertThat(analysis(failing).getDetailPurgedAt()).isNull();
		assertThat(detailRows(next)).isZero();
		assertThat(detailRows(last)).isZero();
		verify(details, times(1)).deleteDetail(failing);
		assertThat(output).contains("분석 " + failing + "의 상세 보관 만료 정리에 실패했다")
				.doesNotContain(SENSITIVE);

		// 다음 주기에 실패 대상을 다시 시도한다. 원인이 사라지면 지워진다.
		assertThat(detailCleanup.purgeDue()).isZero();
		verify(details, times(2)).deleteDetail(failing);
		reset(details);
		assertThat(detailCleanup.purgeDue()).isEqualTo(1);
		assertThat(detailRows(failing)).isZero();
		assertThat(analysis(failing).getDetailPurgedAt()).isNotNull();
	}

	/** 묶음 크기(2)만큼의 실패 대상이 맨 앞에 계속 남아도 뒤의 대상은 매 주기 처리된다. */
	@Test
	void repeatedFailuresDoNotBlockLaterTargets() {
		Scenario a = scenario();
		Scenario b = scenario();
		Scenario c = scenario();
		long failingA = sentSuccess(a);
		long failingB = sentSuccess(b);
		long healthy = sentSuccess(c);
		expireEarlier(a);
		expireEarlier(b);
		failOn(List.of(failingA, failingB));
		CLOCK.advance(Duration.ofHours(2));

		assertThat(detailCleanup.purgeDue()).isEqualTo(1);
		assertThat(detailRows(healthy)).isZero();

		assertThat(detailCleanup.purgeDue()).isZero();
		verify(details, times(2)).deleteDetail(failingA);
		verify(details, times(2)).deleteDetail(failingB);
		assertThat(analysis(failingA).getDetailPurgedAt()).isNull();
		assertThat(analysis(failingB).getDetailPurgedAt()).isNull();
	}

	/** 기한을 당겨 정리 순서의 맨 앞에 둔다. 파일 기한보다 뒤라 CHECK를 지킨다. */
	private void expireEarlier(Scenario scenario) {
		jdbc.update("UPDATE receipt_image SET detail_expires_at = detail_expires_at - INTERVAL 10 MINUTE "
				+ "WHERE receipt_id = ?", scenario.receiptId());
	}

	/** 고른 시도의 삭제는 행을 지운 뒤 실패시킨다(롤백 대상). 다른 시도는 그대로 지운다. */
	private void failOn(List<Long> analysisIds) {
		doAnswer(invocation -> {
			invocation.callRealMethod();
			if (analysisIds.contains(invocation.<Long>getArgument(0))) {
				throw new IllegalStateException(SENSITIVE);
			}
			return null;
		}).when(details).deleteDetail(anyLong());
	}

	@SafeVarargs
	private static <T> List<T> concurrently(Callable<T>... tasks) throws Exception {
		ExecutorService threads = Executors.newFixedThreadPool(tasks.length);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<T>> futures = new ArrayList<>();
			for (Callable<T> task : tasks) {
				futures.add(threads.submit(() -> {
					start.await();
					return task.call();
				}));
			}
			start.countDown();
			List<T> results = new ArrayList<>();
			for (Future<T> future : futures) {
				results.add(future.get(30, TimeUnit.SECONDS));
			}
			return results;
		} finally {
			threads.shutdownNow();
		}
	}

	private static Path tempDirectory() {
		try {
			return Files.createTempDirectory("miri-receipt-retention");
		} catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	private record Scenario(long recruitmentId, long receiptId, long hostCroffle, long memberCroffle) {
	}

}
