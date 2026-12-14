package com.miri.backend.receipt;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.extraction;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.purchase.dto.ApplyAllRequest;
import com.miri.backend.purchase.service.PurchaseService;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ReceiptImageAnalyzer;
import com.miri.backend.receipt.analysis.ReceiptImageInput;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.ReceiptAnalysis.DispatchState;
import com.miri.backend.receipt.domain.ReceiptAnalysis.InvalidationCode;
import com.miri.backend.receipt.domain.ReceiptAnalysis.Status;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.service.ReceiptAnalysisJobs;
import com.miri.backend.receipt.service.ReceiptAnalysisRecorder;
import com.miri.backend.receipt.service.ReceiptAnalysisTransactions;
import com.miri.backend.receipt.service.ReceiptAnalysisTransactions.Recording;
import com.miri.backend.receipt.service.ReceiptAnalysisWorker;
import com.miri.backend.receipt.service.ReceiptImageTransactions;
import com.miri.backend.receipt.storage.LocalReceiptImageStorage;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.dto.CancelRequest;
import com.miri.backend.recruitment.service.RecruitmentService;

/**
 * 분석 Worker(Task 8-6)를 Testcontainers MySQL에서 확인한다. 주기 실행은 끄고({@code cleanup-enabled=false}) 테스트가 접수·선점·
 * 정리·실행을 직접 부른다. 분석기는 결과와 지연을 조절할 수 있는 테스트 분석기로 바꾼다. 실제 LLM은 호출하지 않는다.
 */
@SpringBootTest(properties = {"miri.receipt.cleanup-enabled=false", "miri.receipt.analysis.analyzer=fake",
		"miri.receipt.analysis.max-pending=3"})
@Import(TestcontainersConfiguration.class)
class ReceiptAnalysisWorkerTests {

	private static final SharedClock CLOCK = new SharedClock();

	private static final ControlledAnalyzer ANALYZER = new ControlledAnalyzer();

	private static final Path STORAGE = tempDirectory();

	private static final byte[] IMAGE = "fake-png-bytes".getBytes(StandardCharsets.UTF_8);

	@TestBean
	private Clock clock;

	@TestBean
	private ReceiptImageAnalyzer analyzer;

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ReceiptAnalysisWorker worker;

	@Autowired
	private ReceiptAnalysisJobs jobs;

	@Autowired
	private ReceiptAnalysisRecorder recorder;

	@Autowired
	private ReceiptAnalysisTransactions transactions;

	@Autowired
	private ReceiptAnalysisRepository analyses;

	@Autowired
	private ReceiptImageTransactions imageTransactions;

	@Autowired
	private PurchaseService purchaseService;

	@Autowired
	private RecruitmentService recruitmentService;

	@Autowired
	private LocalReceiptImageStorage storage;

	private RecruitmentFixture fixture;

	private ReceiptAnalysisTestData data;

	private MockMvc mvc;

	private long host;

	private long participant;

	static Clock clock() {
		return CLOCK;
	}

	static ReceiptImageAnalyzer analyzer() {
		return ANALYZER;
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("miri.receipt.storage-root", STORAGE::toString);
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(ReceiptAnalysisTestData.NOW);
		ANALYZER.reset();
		fixture = new RecruitmentFixture(jdbc);
		data = new ReceiptAnalysisTestData(jdbc);
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		host = fixture.member("worker-host@example.com", "workerhost");
		participant = fixture.member("worker-member@example.com", "workermember");
		OrderTestData.catalog(jdbc);
	}

	@AfterEach
	void cleanUp() {
		ANALYZER.release();
		awaitIdle();
		data.deleteAll();
		fixture.deleteAll();
	}

	@AfterAll
	static void removeStorage() throws IOException {
		try (var files = Files.walk(STORAGE)) {
			files.sorted((a, b) -> b.getNameCount() - a.getNameCount()).forEach(path -> path.toFile().delete());
		}
	}

	/** 담당자 크로플 1잔, 참여자 크로플 1잔. 리비전 1의 실제 저장 파일이 있다. */
	private Scenario scenario() {
		long recruitment = data.purchasingRecruitment(host);
		data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		data.orderItem(data.participation(recruitment, participant), 101, "크로플", 1);
		long receiptId = data.receipt(recruitment);
		storeFile(receiptId, 1);
		return new Scenario(recruitment, receiptId);
	}

	private void storeFile(long receiptId, long revision) {
		byte[] key = jdbc.queryForObject("SELECT storage_key FROM receipt_image WHERE receipt_id = ? AND revision = ?",
				byte[].class, receiptId, revision);
		var buffer = java.nio.ByteBuffer.wrap(key);
		try {
			storage.put(new StorageKey(new UUID(buffer.getLong(), buffer.getLong())), new ByteArrayInputStream(IMAGE),
					IMAGE.length);
		} catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	private ResultActions request(Scenario scenario, UUID key, String body) throws Exception {
		return mvc.perform(post(url(scenario) + "/analyses").with(asActor(host)).with(csrf().asHeader())
				.header("Idempotency-Key", key.toString()).contentType(MediaType.APPLICATION_JSON).content(body));
	}

	private long accept(Scenario scenario) throws Exception {
		String response = request(scenario, UUID.randomUUID(), "{\"receiptRevision\":1}")
				.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
		return Long.parseLong(response.replaceAll(".*\"analysisId\":(\\d+).*", "$1"));
	}

	private static String url(Scenario scenario) {
		return "/api/recruitments/" + scenario.recruitmentId() + "/receipt";
	}

	private ReceiptAnalysis analysis(long id) {
		return analyses.findById(id).orElseThrow();
	}

	private long detailRows(long analysisId) {
		return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM comparison_item WHERE analysis_id = ?) "
				+ "+ (SELECT COUNT(*) FROM analysis_line WHERE analysis_id = ?)", Long.class, analysisId, analysisId);
	}

	/** 실행 스레드에서 작업을 시작하고 분석기에 들어올 때까지 기다린다. */
	private Future<?> startBlocked(ExecutorService threads, Scenario scenario, long analysisId)
			throws InterruptedException {
		ANALYZER.block();
		Future<?> running = threads.submit(() -> worker.process(scenario.recruitmentId(), analysisId));
		assertThat(ANALYZER.entered.await(10, TimeUnit.SECONDS)).isTrue();
		return running;
	}

	private void awaitIdle() {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
		while (worker.inFlightCount() > 0 && System.nanoTime() < deadline) {
			Thread.onSpinWait();
		}
		assertThat(worker.inFlightCount()).isZero();
	}

	// 접수

	@Test
	void acceptsRequestsAndRunsTheFakeAnalyzerOutsideTransactions() throws Exception {
		Scenario scenario = scenario();
		UUID key = UUID.randomUUID();
		String body = "{\"receiptRevision\":1}";

		String location = request(scenario, key, body).andExpect(status().isAccepted())
				.andExpect(jsonPath("$.receiptRevision").value(1)).andExpect(jsonPath("$.status").value("PENDING"))
				.andReturn().getResponse().getHeader("Location");
		long id = analyses.findAll().getFirst().getId();
		assertThat(location).isEqualTo(url(scenario) + "/analyses/" + id);
		// 아직 진행 중인 같은 요청의 재전송은 같은 시도를 202로 돌려준다.
		request(scenario, key, body).andExpect(status().isAccepted()).andExpect(jsonPath("$.analysisId").value(id));
		assertThat(analyses.count()).isOne();
		ReceiptAnalysis pending = analysis(id);
		assertThat(pending.getAnalyzerMode()).isEqualTo(ReceiptAnalysis.AnalyzerMode.FAKE);
		assertThat(pending.getPromptVersion()).isEqualTo("receipt-v4-common");
		assertThat(pending.getMatcherVersion()).isEqualTo("matcher-v1");

		worker.process(scenario.recruitmentId(), id);

		assertThat(analysis(id).getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(ANALYZER.calls).hasValue(1);
		assertThat(ANALYZER.lastInput.imageBytes()).isEqualTo(IMAGE);
		assertThat(ANALYZER.lastInput.mediaType()).isEqualTo("image/png");
		assertThat(ANALYZER.lastInput.promptVersion()).isEqualTo("receipt-v4-common");
		// 파일 읽기와 분석기 호출 중에는 트랜잭션이 없다.
		assertThat(ANALYZER.transactionActive).isFalse();
		request(scenario, key, body).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCEEDED"));
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.effectiveAnalysisId").value(id))
				.andExpect(jsonPath("$.analysisEditable").value(true))
				.andExpect(jsonPath("$.remainingCalls").value(2));
	}

	@ParameterizedTest
	@CsvSource({"메가MGC커피 가천대역점, receipt-v4-mega", "빽다방 성남가천대역점, receipt-v4-paik",
			"스타벅스 가천대학교점, receipt-v4-starbucks", "가천커피, receipt-v4-common"})
	void pinsRecruitmentCafeRulesUntilDispatch(String cafe, String expected) throws Exception {
		ANALYZER.external = true;
		ANALYZER.next = new AnalysisOutcome.Success(croffle(), DeliveryEvidence.SENT);
		Scenario scenario = scenario();
		jdbc.update("UPDATE cafe SET name = ? WHERE id = ?", cafe, OrderTestData.CAFE);
		long id = accept(scenario);
		assertThat(analysis(id).getPromptVersion()).isEqualTo(expected);

		// 접수 뒤 표시명이 바뀌어도 선점 시점에 규칙을 다시 선택하지 않는다.
		jdbc.update("UPDATE cafe SET name = '변경된 지점' WHERE id = ?", OrderTestData.CAFE);
		worker.process(scenario.recruitmentId(), id);
		assertThat(analysis(id).getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(ANALYZER.lastInput.promptVersion()).isEqualTo(expected);
	}

	@Test
	void rejectsMalformedRequests() throws Exception {
		Scenario scenario = scenario();
		String path = url(scenario) + "/analyses";
		mvc.perform(post(path).with(asActor(host)).with(csrf().asHeader()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptRevision\":1}")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
		mvc.perform(post(path).with(asActor(host)).with(csrf().asHeader()).header("Idempotency-Key", "not-a-uuid")
				.contentType(MediaType.APPLICATION_JSON).content("{\"receiptRevision\":1}"))
				.andExpect(status().isBadRequest());
		for (String body : List.of("{}", "{\"receiptRevision\":1,\"extra\":1}",
				"{\"receiptRevision\":1,\"receiptRevision\":1}", "{\"receiptRevision\":\"1\"}",
				"{\"receiptRevision\":1.0}", "{\"receiptRevision\":0}", "{\"receiptRevision\":4294967296}",
				"{\"receiptRevision\":null}", "{\"receiptRevision\":1} {}", "[]")) {
			request(scenario, UUID.randomUUID(), body).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
		}
		assertThat(analyses.count()).isZero();
	}

	@Test
	void keepsHostPurchaseAndRevisionChecks() throws Exception {
		Scenario scenario = scenario();
		String path = url(scenario) + "/analyses";
		mvc.perform(post(path).with(asActor(participant)).with(csrf().asHeader())
				.header("Idempotency-Key", UUID.randomUUID().toString()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptRevision\":1}")).andExpect(status().isForbidden());
		request(scenario, UUID.randomUUID(), "{\"receiptRevision\":2}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVISION_CONFLICT"));

		UUID key = UUID.randomUUID();
		request(scenario, key, "{\"receiptRevision\":1}").andExpect(status().isAccepted());
		request(scenario, UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_IN_PROGRESS"));
		// 같은 키에 다른 리비전은 상태 검사보다 먼저 거절한다.
		request(scenario, key, "{\"receiptRevision\":2}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_IDEMPOTENCY_CONFLICT"));

		long withoutReceipt = data.purchasingRecruitment(host);
		request(new Scenario(withoutReceipt, 0), UUID.randomUUID(), "{\"receiptRevision\":1}")
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECEIPT_NOT_FOUND"));

		Scenario expired = scenario();
		CLOCK.set(ReceiptAnalysisTestData.FILE_EXPIRES);
		request(expired, UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isGone())
				.andExpect(jsonPath("$.code").value("RECEIPT_IMAGE_EXPIRED"));

		// 구매가 끝나면 신규 접수는 409지만 같은 키의 재전송은 원래 결과를 돌려준다.
		CLOCK.set(ReceiptAnalysisTestData.NOW);
		data.confirmPurchase(scenario.recruitmentId());
		request(scenario, UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PURCHASE_NOT_IN_PROGRESS"));
		request(scenario, key, "{\"receiptRevision\":1}").andExpect(status().isAccepted());
	}

	@Test
	void concurrentRequestsLeaveOneActiveAttempt() throws Exception {
		Scenario different = scenario();
		List<Integer> statuses = concurrently(2, () -> request(different, UUID.randomUUID(), "{\"receiptRevision\":1}")
				.andReturn().getResponse().getStatus());
		assertThat(statuses).containsExactlyInAnyOrder(202, 409);

		Scenario same = scenario();
		UUID key = UUID.randomUUID();
		List<Integer> replays = concurrently(2,
				() -> request(same, key, "{\"receiptRevision\":1}").andReturn().getResponse().getStatus());
		assertThat(replays).containsExactly(202, 202);
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM receipt_analysis WHERE receipt_id = ?", Long.class,
				same.receiptId())).isOne();
	}

	@Test
	void limitsWaitingRequestsAcrossTheService() throws Exception {
		accept(scenario());
		accept(scenario());
		accept(scenario());
		request(scenario(), UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_BUSY"));
		// 대기 기한이 지난 작업은 대기량에 세지 않는다.
		CLOCK.advance(Duration.ofMinutes(5));
		request(scenario(), UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isAccepted());
	}

	// 선점과 만료

	@Test
	void onlyOneConcurrentClaimWins() throws Exception {
		Scenario scenario = scenario();
		long id = accept(scenario);

		List<Optional<ReceiptAnalysisJobs.Claim>> claims = concurrently(2,
				() -> jobs.claim(scenario.recruitmentId(), id, false));

		assertThat(claims).filteredOn(Optional::isPresent).hasSize(1);
		assertThat(analysis(id).getStatus()).isEqualTo(Status.RUNNING);
		assertThat(analysis(id).getLeaseUntil()).isEqualTo(ReceiptAnalysisTestData.NOW.plusSeconds(60));
	}

	@Test
	void expiresWaitingAndRunningJobsWithoutResending() throws Exception {
		Scenario waiting = scenario();
		long pendingId = accept(waiting);
		CLOCK.advance(Duration.ofMinutes(5));
		worker.sweep();
		assertThat(analysis(pendingId).getStatus()).isEqualTo(Status.FAILED);
		assertThat(analysis(pendingId).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);

		Scenario running = scenario();
		long runningId = accept(running);
		ReceiptAnalysisJobs.Claim claim = jobs.claim(running.recruitmentId(), runningId, false).orElseThrow();
		// 재기동으로 실행이 끊겨도 DB의 RUNNING은 다시 넘겨지지 않는다.
		assertThat(worker.dispatch()).isZero();
		CLOCK.advance(Duration.ofSeconds(60));
		worker.sweep();
		assertThat(analysis(runningId).getStatus()).isEqualTo(Status.FAILED);
		assertThat(analysis(runningId).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
		assertThat(recorder.complete(runningId, claim.token(), fakeSuccess())).isEqualTo(Recording.NOT_OWNER);
		assertThat(detailRows(runningId)).isZero();
		assertThat(ANALYZER.calls).hasValue(0);
	}

	@Test
	void pendingJobsAreFoundAgainAndRunOnWorkerThreads() throws Exception {
		Scenario scenario = scenario();
		long id = accept(scenario);

		assertThat(worker.dispatch()).isOne();
		awaitIdle();

		assertThat(analysis(id).getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(ANALYZER.threadName).startsWith("receipt-analysis-");
	}

	@Test
	void saturatedWorkerLeavesTheRestPending() throws Exception {
		long first = accept(scenario());
		long second = accept(scenario());
		long third = accept(scenario());
		ANALYZER.block();

		assertThat(worker.dispatch()).isEqualTo(2);
		assertThat(ANALYZER.entered.await(10, TimeUnit.SECONDS)).isTrue();
		assertThat(worker.dispatch()).isZero();
		assertThat(analysis(third).getStatus()).isEqualTo(Status.PENDING);

		ANALYZER.release();
		awaitIdle();
		assertThat(List.of(analysis(first).getStatus(), analysis(second).getStatus())).containsOnly(Status.SUCCEEDED);
		assertThat(worker.dispatch()).isOne();
		awaitIdle();
		assertThat(analysis(third).getStatus()).isEqualTo(Status.SUCCEEDED);
	}

	// 무효화와 늦은 결과

	@Test
	void replacementInvalidatesRunningAndWaitingAttempts() throws Exception {
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try {
			Scenario scenario = scenario();
			long running = accept(scenario);
			Future<?> blocked = startBlocked(threads, scenario, running);

			replace(scenario, 1);

			assertThat(analysis(running).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(analysis(running).getInvalidationCode()).isEqualTo(InvalidationCode.REPLACED);
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);
			assertThat(analysis(running).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(detailRows(running)).isZero();

			// 선점 전 대기 작업도 교체 트랜잭션에서 무효화되고 선점되지 않는다.
			storeFile(scenario.receiptId(), 2);
			String response = request(scenario, UUID.randomUUID(), "{\"receiptRevision\":2}")
					.andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
			long waiting = Long.parseLong(response.replaceAll(".*\"analysisId\":(\\d+).*", "$1"));
			replace(scenario, 2);
			assertThat(analysis(waiting).getInvalidationCode()).isEqualTo(InvalidationCode.REPLACED);
			assertThat(jobs.claim(scenario.recruitmentId(), waiting, false)).isEmpty();
			mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
					.andExpect(jsonPath("$.latestAttempt").value(org.hamcrest.Matchers.nullValue()));
		} finally {
			threads.shutdownNow();
		}
	}

	@Test
	void purchaseConfirmationAndCancellationInvalidateRunningAttempts() throws Exception {
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try {
			Scenario confirmed = scenario();
			long first = accept(confirmed);
			Future<?> blocked = startBlocked(threads, confirmed, first);
			purchaseService.applyAll(host, confirmed.recruitmentId(), new ApplyAllRequest(false));
			purchaseService.confirm(host, confirmed.recruitmentId());
			assertThat(analysis(first).getInvalidationCode()).isEqualTo(InvalidationCode.PURCHASE_ENDED);
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);
			assertThat(analysis(first).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(detailRows(first)).isZero();

			ANALYZER.reset();
			Scenario cancelled = scenario();
			long second = accept(cancelled);
			blocked = startBlocked(threads, cancelled, second);
			recruitmentService.cancel(host, cancelled.recruitmentId(), new CancelRequest("가게 휴무", true));
			assertThat(analysis(second).getInvalidationCode()).isEqualTo(InvalidationCode.PURCHASE_ENDED);
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);
			assertThat(analysis(second).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(detailRows(second)).isZero();
		} finally {
			threads.shutdownNow();
		}
	}

	@Test
	void imageExpiryInvalidatesActiveAttempts() throws Exception {
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try {
			// 대기·실행 기한 안에서 이미지 기한만 지나게 한다.
			CLOCK.set(ReceiptAnalysisTestData.FILE_EXPIRES.minusSeconds(10));
			Scenario scenario = scenario();
			long running = accept(scenario);
			Future<?> blocked = startBlocked(threads, scenario, running);
			Scenario waiting = scenario();
			long pending = accept(waiting);

			CLOCK.set(ReceiptAnalysisTestData.FILE_EXPIRES);
			worker.sweep();

			assertThat(List.of(analysis(running).getInvalidationCode(), analysis(pending).getInvalidationCode()))
					.containsOnly(InvalidationCode.IMAGE_EXPIRED);
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);
			assertThat(detailRows(running)).isZero();
		} finally {
			threads.shutdownNow();
		}
	}

	@Test
	void failedReanalysisKeepsThePreviousSuccess() throws Exception {
		Scenario scenario = scenario();
		long first = accept(scenario);
		worker.process(scenario.recruitmentId(), first);

		ANALYZER.next = new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT);
		long second = accept(scenario);
		worker.process(scenario.recruitmentId(), second);

		assertThat(analysis(second).getFailureCode()).isEqualTo(AnalysisFailureCode.TIMEOUT);
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.latestAttempt.status").value("FAILED"))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(first))
				.andExpect(jsonPath("$.analysisEditable").value(true));
	}

	@Test
	void analyzerExceptionsAndMissingFilesBecomeFailures() throws Exception {
		Scenario thrown = scenario();
		long id = accept(thrown);
		ANALYZER.throwing = true;
		worker.process(thrown.recruitmentId(), id);
		assertThat(analysis(id).getFailureCode()).isEqualTo(AnalysisFailureCode.PROVIDER_UNAVAILABLE);

		ANALYZER.reset();
		long recruitment = data.purchasingRecruitment(host);
		data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		Scenario missing = new Scenario(recruitment, data.receipt(recruitment));
		long missingFile = accept(missing);
		worker.process(missing.recruitmentId(), missingFile);
		assertThat(analysis(missingFile).getFailureCode()).isEqualTo(AnalysisFailureCode.IMAGE_UNAVAILABLE);
		assertThat(ANALYZER.calls).hasValue(0);
	}

	@Test
	void changedSettingsDoNotRunOldAttempts() throws Exception {
		Scenario scenario = scenario();
		long id = accept(scenario);
		jdbc.update("UPDATE receipt_analysis SET prompt_version = 'receipt-v0' WHERE id = ?", id);

		assertThat(jobs.claim(scenario.recruitmentId(), id, false)).isEmpty();

		assertThat(analysis(id).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
	}

	// 외부 분석기 호출 회계

	@Test
	void externalAttemptsAreReservedChargedAndReleased() throws Exception {
		ANALYZER.external = true;
		Scenario scenario = scenario();
		long first = accept(scenario);
		assertThat(analysis(first).getAnalyzerMode()).isEqualTo(ReceiptAnalysis.AnalyzerMode.EXTERNAL);
		remainingCalls(scenario, 1);
		ANALYZER.next = new AnalysisOutcome.Success(croffle(), DeliveryEvidence.SENT);
		worker.process(scenario.recruitmentId(), first);
		assertThat(analysis(first).getDispatchState()).isEqualTo(DispatchState.SENT);
		assertThat(analysis(first).getDispatchStartedAt()).isNotNull();
		remainingCalls(scenario, 1);

		// 보내지 않았음이 확인된 실패는 예약을 풀어 준다.
		long released = accept(scenario);
		remainingCalls(scenario, 0);
		ANALYZER.next = new AnalysisOutcome.Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT);
		worker.process(scenario.recruitmentId(), released);
		assertThat(analysis(released).getDispatchState()).isEqualTo(DispatchState.NOT_SENT);
		remainingCalls(scenario, 1);

		long charged = accept(scenario);
		ANALYZER.next = new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.UNCERTAIN);
		worker.process(scenario.recruitmentId(), charged);
		assertThat(analysis(charged).getDispatchState()).isEqualTo(DispatchState.UNCERTAIN);
		remainingCalls(scenario, 0);
		request(scenario, UUID.randomUUID(), "{\"receiptRevision\":1}").andExpect(status().isTooManyRequests())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_LIMIT_REACHED"));
	}

	@Test
	void lateEvidenceOnlyUpdatesAccounting() throws Exception {
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try {
			ANALYZER.external = true;
			Scenario scenario = scenario();
			long id = accept(scenario);
			ANALYZER.next = new AnalysisOutcome.Success(croffle(), DeliveryEvidence.SENT);
			Future<?> blocked = startBlocked(threads, scenario, id);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.DISPATCHING);

			// 전송 예약 뒤 실행 기한이 지나면 전송 불명으로 끝나고, 늦게 온 전송 증거는 회계에만 남는다.
			CLOCK.advance(Duration.ofSeconds(60));
			worker.sweep();
			assertThat(analysis(id).getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.UNCERTAIN);
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);

			assertThat(analysis(id).getStatus()).isEqualTo(Status.FAILED);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.SENT);
			assertThat(detailRows(id)).isZero();
		} finally {
			threads.shutdownNow();
		}
	}

	/** 독립 검증 P2-1: 실행 중 무효화된 외부 시도의 전송 예약도 실행 기한이 지나면 전송 불명이 된다. */
	@Test
	void invalidatedDispatchReservationBecomesUncertainAfterTheLease() throws Exception {
		ExecutorService threads = Executors.newSingleThreadExecutor();
		try {
			ANALYZER.external = true;
			Scenario scenario = scenario();
			long id = accept(scenario);
			ANALYZER.next = new AnalysisOutcome.Success(croffle(), DeliveryEvidence.SENT);
			Future<?> blocked = startBlocked(threads, scenario, id);
			replace(scenario, 1);
			assertThat(analysis(id).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.DISPATCHING);

			worker.sweep();
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.DISPATCHING);

			CLOCK.advance(Duration.ofSeconds(60));
			worker.sweep();
			assertThat(analysis(id).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(analysis(id).getInvalidationCode()).isEqualTo(InvalidationCode.REPLACED);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.UNCERTAIN);
			// 전송 불명도 차감한다.
			remainingCalls(scenario, 1);

			// 늦게 온 전송 증거는 회계에만 반영되고 무효화는 유지된다.
			ANALYZER.release();
			blocked.get(10, TimeUnit.SECONDS);
			assertThat(analysis(id).getStatus()).isEqualTo(Status.INVALIDATED);
			assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.SENT);
			assertThat(detailRows(id)).isZero();
			remainingCalls(scenario, 1);
		} finally {
			threads.shutdownNow();
		}
	}

	@Test
	void externalDispatchIsNotReservedAfterTheImageWasReplaced() throws Exception {
		ANALYZER.external = true;
		Scenario scenario = scenario();
		long id = accept(scenario);
		ReceiptAnalysisJobs.Claim claim = jobs.claim(scenario.recruitmentId(), id, true).orElseThrow();
		replace(scenario, 1);

		assertThat(transactions.reserveDispatch(scenario.recruitmentId(), id, claim.token())).isFalse();

		assertThat(analysis(id).getStatus()).isEqualTo(Status.INVALIDATED);
		assertThat(analysis(id).getDispatchState()).isEqualTo(DispatchState.NOT_SENT);
		// 끝난 미전송 외부 작업은 예약을 풀어 준다.
		remainingCalls(scenario, 2);
	}

	private void remainingCalls(Scenario scenario, int expected) throws Exception {
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.remainingCalls").value(expected));
	}

	private void replace(Scenario scenario, long expectedRevision) {
		imageTransactions.register(host, scenario.recruitmentId(), expectedRevision, UUID.randomUUID(), new byte[32],
				new StorageKey(UUID.randomUUID()), "image/png", 1000, 400, 300);
	}

	private static AnalysisOutcome fakeSuccess() {
		return new AnalysisOutcome.Success(croffle(), DeliveryEvidence.NOT_SENT);
	}

	private static byte[] croffle() {
		return extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2));
	}

	private static <T> List<T> concurrently(int count, Callable<T> task) throws Exception {
		ExecutorService threads = Executors.newFixedThreadPool(count);
		try {
			CountDownLatch start = new CountDownLatch(1);
			List<Future<T>> futures = new ArrayList<>();
			for (int i = 0; i < count; i++) {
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
			return Files.createTempDirectory("miri-receipt-worker");
		} catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	private record Scenario(long recruitmentId, long receiptId) {
	}

	/** 결과, 지연, 외부 여부를 조절하는 테스트 분석기. 호출 정보만 기록하고 이미지를 해석하지 않는다. */
	static final class ControlledAnalyzer implements ReceiptImageAnalyzer {

		final AtomicInteger calls = new AtomicInteger();

		volatile boolean external;

		volatile boolean throwing;

		volatile AnalysisOutcome next;

		volatile ReceiptImageInput lastInput;

		volatile boolean transactionActive;

		volatile String threadName;

		volatile CountDownLatch entered = new CountDownLatch(1);

		volatile CountDownLatch gate;

		void reset() {
			release();
			calls.set(0);
			external = false;
			throwing = false;
			next = fakeSuccess();
			lastInput = null;
			transactionActive = false;
			threadName = null;
			entered = new CountDownLatch(1);
			gate = null;
		}

		void block() {
			entered = new CountDownLatch(1);
			gate = new CountDownLatch(1);
		}

		void release() {
			CountDownLatch current = gate;
			if (current != null) {
				current.countDown();
			}
		}

		@Override
		public AnalysisOutcome analyze(ReceiptImageInput input) {
			calls.incrementAndGet();
			lastInput = input;
			transactionActive = TransactionSynchronizationManager.isActualTransactionActive();
			threadName = Thread.currentThread().getName();
			entered.countDown();
			CountDownLatch current = gate;
			if (current != null) {
				try {
					current.await(10, TimeUnit.SECONDS);
				} catch (InterruptedException interrupted) {
					Thread.currentThread().interrupt();
				}
			}
			if (throwing) {
				throw new IllegalStateException("분석기 실패 주입");
			}
			return next;
		}

		@Override
		public boolean external() {
			return external;
		}

	}

}
