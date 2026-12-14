package com.miri.backend.receipt;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.extraction;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ExtractionValidationResult;
import com.miri.backend.receipt.analysis.ReceiptExtractionValidator;
import com.miri.backend.receipt.comparison.AnalysisLineResult;
import com.miri.backend.receipt.comparison.ComparisonInput;
import com.miri.backend.receipt.comparison.ComparisonItem;
import com.miri.backend.receipt.comparison.OptionLabel;
import com.miri.backend.receipt.comparison.OrderedItem;
import com.miri.backend.receipt.comparison.ReceiptComparator;
import com.miri.backend.receipt.comparison.ReceiptComparison;
import com.miri.backend.receipt.comparison.ReceiptLayout;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.service.ComparisonInputAssembler;
import com.miri.backend.receipt.service.ReceiptAnalysisQueries;
import com.miri.backend.receipt.service.ReceiptAnalysisRecorder;
import com.miri.backend.receipt.service.ReceiptAnalysisTransactions.Recording;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.miri.backend.recruitment.domain.Recruitment;
import com.miri.backend.recruitment.repository.RecruitmentRepository;

/**
 * 비교 입력 조립(8-4c)과 분석 결과 저장·조회(8-5a)를 Testcontainers MySQL에서 확인한다.
 *
 * <p>Worker(8-6)가 없으므로 시도 행은 엔티티로 직접 만들고 선점 상태로 저장한 뒤, Worker가 부를 진입점
 * {@link ReceiptAnalysisRecorder#complete}에 분석기 결과를 넘긴다. 실제 LLM은 호출하지 않는다.
 *
 * <p>기본 주문: 담당자 크로플 1잔, 참여자 크로플 1잔과 아메리카노(ICE) 2잔.
 */
@SpringBootTest(properties = "miri.receipt.cleanup-enabled=false")
@Import(TestcontainersConfiguration.class)
class ReceiptAnalysisResultTests {

	private static final SharedClock CLOCK = new SharedClock();

	private static final Instant NOW = ReceiptAnalysisTestData.NOW;

	private static final Path STORAGE = tempDirectory();

	private static final Object[] ICE = {5001L, "온도", "ICE"};

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private TransactionTemplate transactions;

	@Autowired
	private ReceiptAnalysisRecorder recorder;

	@Autowired
	private ReceiptAnalysisRepository analyses;

	@Autowired
	private ReceiptAnalysisQueries queries;

	@Autowired
	private ComparisonInputAssembler assembler;

	@Autowired
	private RecruitmentRepository recruitments;

	@MockitoSpyBean
	private AnalysisDetailStore details;

	private RecruitmentFixture fixture;

	private ReceiptAnalysisTestData data;

	private MockMvc mvc;

	private long host;

	private long participant;

	private long outsider;

	static Clock clock() {
		return CLOCK;
	}

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("miri.receipt.storage-root", STORAGE::toString);
	}

	@BeforeEach
	void setUp() {
		CLOCK.set(NOW);
		fixture = new RecruitmentFixture(jdbc);
		data = new ReceiptAnalysisTestData(jdbc);
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		host = fixture.member("analysis-host@example.com", "analysishost");
		participant = fixture.member("analysis-member@example.com", "analysismember");
		outsider = fixture.member("analysis-outsider@example.com", "analysisoutsider");
		OrderTestData.catalog(jdbc);
	}

	@AfterEach
	void cleanUp() {
		reset(details);
		data.deleteAll();
		fixture.deleteAll();
	}

	@AfterAll
	static void removeStorageDirectory() throws IOException {
		Files.deleteIfExists(STORAGE);
	}

	private void loadRealCatalog() {
		fixture.deleteAll();
		for (String file : List.of("0001-initial-load.sql", "0002-custom-options.sql")) {
			var sql = new FileSystemResource(Path.of("sql/cafe-menu-data/changes", file));
			new ResourceDatabasePopulator(false, false, "UTF-8", sql)
				.execute(jdbc.getDataSource());
		}
	}

	/** R10 정답표에서 재구성한 유료 샷 주문. R15와 같은 메뉴지만 각얼음만으로는 일치할 수 없다. */
	@Test
	void r10NeedsShotEvidenceOnRealCatalog() {
		loadRealCatalog();
		long buyer = fixture.member("r10@example.com", "shotbuyer");
		long recruitment = data.purchasingRecruitment(buyer);
		data.orderItem(data.participation(recruitment, buyer), 1102, "아메리카노", 1,
				new Object[] {110003L, "온도", "ICE"}, new Object[] {110235L, "샷 추가", "샷 추가"});
		var original = assemble(new Scenario(recruitment, data.receipt(recruitment)));
		var input = new ComparisonInput(original.cafeId(), original.orderedItems(), original.catalog(), ReceiptLayout.PAIK);
		String base = "아메리카노(ICED) 1\nㄴ각얼음 1";
		var shot = line(base + "\nㄴ에스프레소 1샷 추가 1", "아메리카노", "ICE", List.of("각얼음", "에스프레소 1샷 추가"), 1);
		var missing = line(base, "아메리카노", "ICE", List.of("각얼음"), 1);
		var unknown = line(base + "\nㄴ유료변경 1", "아메리카노", "ICE", List.of("각얼음", "유료변경"), 1);
		var match = ReceiptComparator.compare(valid(extraction("COMPLETE", shot)), input).items().getFirst();
		assertThat(match.result()).isEqualTo(ComparisonItem.Result.MATCH);
		assertThat(match.receiptQuantity()).isEqualTo(1L);
		for (var json : List.of(extraction("COMPLETE", missing), extraction("COMPLETE", unknown), extraction("PARTIAL", shot))) {
			assertThat(ReceiptComparator.compare(valid(json), input).items().getFirst().result())
				.isEqualTo(ComparisonItem.Result.UNKNOWN);
		}
	}

	@Test
	void actualCatalogCountBoundary() {
		loadRealCatalog();
		long buyer = fixture.member("options@example.com", "optionbuyer");
		long recruitment = data.purchasingRecruitment(buyer);
		data.orderItem(data.participation(recruitment, buyer), 1102, "아메리카노", 2,
				new Object[] {110003L, "온도", "ICE"}, new Object[] {110235L, "샷 추가", "샷 추가"},
				new Object[] {110237L, "시럽 추가", "시럽 추가"});
		var original = assemble(new Scenario(recruitment, data.receipt(recruitment)));
		var input = new ComparisonInput(original.cafeId(), original.orderedItems(), original.catalog(), ReceiptLayout.PAIK);
		var options = List.of("샷 추가", "시럽 추가");
		var correct = line("아메리카노(ICE) 2\nㄴ샷 추가 2\nㄴ시럽 추가 2", "아메리카노", "ICE", options, 2);
		var match = ReceiptComparator.compare(valid(extraction("COMPLETE", correct)), input).items().getFirst();
		assertThat(match.result()).isEqualTo(ComparisonItem.Result.MATCH);
		assertThat(match.knownQuantity()).isEqualTo(2L);

		for (String count : List.of("수량: 1개", "수량1개", "수량: 01개", "수량: 0개")) {
			var row = line("아메리카노(ICE) 2잔 +샷 추가 " + count + "\nㄴ시럽 추가 2", "아메리카노", "ICE", options, 2);
			var result = ReceiptComparator.compare(valid(extraction("COMPLETE", row)), input);
			assertThat(result.items().getFirst().result()).as(count).isEqualTo(ComparisonItem.Result.UNKNOWN);
			assertThat(result.items().getFirst().knownQuantity()).isZero();
			assertThat(result.lines().getFirst().matchStatus()).isEqualTo(AnalysisLineResult.MatchStatus.UNRESOLVED);
		}
	}

	/** 실측 R15. 사진과 API 키 없이 동일한 V1 판독값을 실데이터에 대조한다. */
	@Test
	void r15MatchesOnRealCatalogAndPreservesInitialEvidence() {
		loadRealCatalog();
		long buyer = fixture.member("r15@example.com", "receiptbuyer");
		long recruitment = data.purchasingRecruitment(buyer);
		data.orderItem(data.participation(recruitment, buyer), 1102, "아메리카노", 1,
				new Object[] {110003L, "온도", "ICE"});
		long receipt = data.receipt(recruitment);
		UUID token = UUID.randomUUID();
		var analysis = ReceiptAnalysis.pending(receipt, 1, UUID.randomUUID(), ReceiptAnalysis.AnalyzerMode.FAKE,
				1, "receipt-v4-paik", "matcher-v3", NOW);
		analysis.claim(token, NOW, NOW.plusSeconds(60));
		long id = analyses.save(analysis).getId();
		String raw = "아메리카노(ICED) 1\nㄴ각얼음 1";
		byte[] r15 = extraction("COMPLETE", line(raw, "아메리카노", "ICE", List.of("각얼음"), 1));
		assertThat(recorder.complete(id, token, success(r15))).isEqualTo(Recording.SUCCEEDED);
		assertThat(jdbc.queryForList("SELECT raw_text FROM analysis_line WHERE analysis_id = ?", String.class, id))
			.containsExactly(raw, raw);
		assertThat(jdbc.queryForList("SELECT JSON_UNQUOTE(JSON_EXTRACT(options, '$[0]')) FROM analysis_line "
				+ "WHERE analysis_id = ?", String.class, id)).containsExactly("각얼음", "각얼음");
		assertThat(jdbc.queryForList("SELECT result FROM comparison_item WHERE analysis_id = ?", String.class, id))
			.containsExactly("MATCH", "MATCH");
		assertThat(jdbc.queryForList("SELECT receipt_quantity FROM comparison_item WHERE analysis_id = ?", Long.class, id))
			.containsExactly(1L, 1L);
	}

	/** 기본 주문과 리비전 1의 영수증을 가진 구매 진행 중 모집. */
	private Scenario scenario() {
		long recruitment = data.purchasingRecruitment(host);
		data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		long member = data.participation(recruitment, participant);
		data.orderItem(member, 101, "크로플", 1);
		data.orderItem(member, 100, "아메리카노", 2, ICE);
		return new Scenario(recruitment, data.receipt(recruitment));
	}

	private Attempt running(Scenario scenario, long revision) {
		UUID token = UUID.randomUUID();
		ReceiptAnalysis analysis = ReceiptAnalysis.pending(scenario.receiptId(), revision, UUID.randomUUID(),
				ReceiptAnalysis.AnalyzerMode.FAKE, 1, "prompt-v1", "matcher-v1", CLOCK.instant());
		analysis.claim(token, CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		return new Attempt(analyses.save(analysis).getId(), token);
	}

	private static AnalysisOutcome success(byte[] json) {
		return new AnalysisOutcome.Success(json, DeliveryEvidence.NOT_SENT);
	}

	private static byte[] croffle(int quantity) {
		return extraction("COMPLETE", line("크로플 " + quantity, "크로플", null, List.of(), quantity));
	}

	private String url(Scenario scenario) {
		return "/api/recruitments/" + scenario.recruitmentId() + "/receipt";
	}

	private ReceiptAnalysis.Status statusOf(long analysisId) {
		return analyses.findById(analysisId).orElseThrow().getStatus();
	}

	private long detailRows(long analysisId) {
		return jdbc.queryForObject("SELECT (SELECT COUNT(*) FROM comparison_item WHERE analysis_id = ?) "
				+ "+ (SELECT COUNT(*) FROM analysis_line WHERE analysis_id = ?)", Long.class, analysisId, analysisId);
	}

	// 8-4c 비교 입력 조립

	@Test
	void assemblesClosedOrderSnapshotsAndTheWholeCafeCatalog() {
		Scenario scenario = scenario();
		// 주문 이후 메뉴·옵션 이름과 판매 여부가 바뀌고 실제 구매 수량이 기록돼도 비교 입력은 주문 시점 스냅샷과 사전 주문 수량이다.
		jdbc.update("UPDATE menu SET name = '크로플 리뉴얼', base_price = 9000 WHERE id = 101");
		jdbc.update("UPDATE menu_option SET name = '아이스', is_active = FALSE WHERE id = 5001");
		jdbc.update("UPDATE order_item SET actual_quantity = 0, shortage_reason = '품절' WHERE menu_id = 100");

		ComparisonInput input = assemble(scenario);

		assertThat(input.cafeId()).isEqualTo(OrderTestData.CAFE);
		assertThat(input.orderedItems()).extracting(OrderedItem::menuName, OrderedItem::quantity)
				.containsExactly(tuple("크로플", 1), tuple("크로플", 1),
						tuple("아메리카노", 2));
		assertThat(input.orderedItems().get(2).options()).containsExactly(new OptionLabel(5001, "온도", "ICE"));
		assertThat(input.orderedItems().get(2).combination().optionIds()).containsExactly(5001L);
		// 판매 중단 메뉴·카테고리·옵션도 넣고, 다른 카페의 메뉴는 넣지 않는다.
		assertThat(input.catalog()).extracting(menu -> menu.menuId() + ":" + menu.name() + ":" + menu.active())
				.containsExactly("100:아메리카노:true", "101:크로플 리뉴얼:true", "102:판매중단 메뉴:false",
						"103:주문불가 메뉴:true", "110:숨은 메뉴:false");
		var americano = input.catalog().getFirst();
		assertThat(americano.groups()).extracting(group -> group.groupId() + ":" + group.minSelect() + "-"
				+ group.maxSelect()).containsExactly("1000:1-1", "1001:0-2");
		assertThat(americano.groups().get(0).options()).extracting(option -> option.optionId() + ":" + option.active())
				.containsExactly("5000:true", "5001:false");
		assertThat(americano.groups().get(1).options()).extracting(option -> option.optionId() + ":" + option.active())
				.containsExactly("5010:true", "5011:true", "5012:false");
	}

	/** Task 9 통합 지점. 결제 필수 모집은 구매 대상의 주문만 비교하고 제외된 참여자의 주문을 부족분으로 보지 않는다. */
	@Test
	void purchaseTargetsLimitTheComparedOrders() {
		Scenario general = scenario();
		Attempt all = running(general, 1);
		assertThat(recorder.complete(all.id(), all.token(), success(croffle(1)))).isEqualTo(Recording.SUCCEEDED);
		assertThat(item(general, all, "크로플")).extracting(ReceiptAnalysisResponse.Item::orderedQuantity,
				ReceiptAnalysisResponse.Item::result).containsExactly(2L, ComparisonItem.Result.MISMATCH);

		Scenario paymentRequired = scenario();
		jdbc.update("UPDATE recruitment SET payment_required = TRUE WHERE id = ?", paymentRequired.recruitmentId());
		data.paid(paymentRequired.recruitmentId(), participant);
		data.orderItem(data.participation(paymentRequired.recruitmentId(), outsider), 101, "크로플", 3);
		assertThat(assemble(paymentRequired).orderedItems()).extracting(OrderedItem::menuName, OrderedItem::quantity)
				.containsExactlyInAnyOrder(tuple("크로플", 1), tuple("크로플", 1), tuple("아메리카노", 2));
		Attempt targetsOnly = running(paymentRequired, 1);
		assertThat(recorder.complete(targetsOnly.id(), targetsOnly.token(), success(extraction("COMPLETE",
				line("크로플 2", "크로플", null, List.of(), 2),
				line("아메리카노 ICE 2", "아메리카노", "ICE", List.of(), 2)))))
				.isEqualTo(Recording.SUCCEEDED);
		ReceiptAnalysisResponse.Snapshot current = detail(paymentRequired, targetsOnly).result().current();
		// 아메리카노의 선택 옵션 미표기는 기존 비교 정책대로 확인 불가다. 구매 대상 수량은 그대로 보존한다.
		assertThat(current.comparisonItems()).extracting(ReceiptAnalysisResponse.Item::menuName,
				ReceiptAnalysisResponse.Item::orderedQuantity, ReceiptAnalysisResponse.Item::result)
				.containsExactlyInAnyOrder(tuple("크로플", 2L, ComparisonItem.Result.MATCH),
						tuple("아메리카노", 2L, ComparisonItem.Result.UNKNOWN));
	}

	// 8-5a 저장

	@Test
	void storesTheSameComparisonInBothSlotsWithTheSuccessState() {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		byte[] json = extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2),
				line("ICE 아메리카노 2", "아메리카노", "ICE", List.of(), 2));

		assertThat(recorder.complete(attempt.id(), attempt.token(), success(json))).isEqualTo(Recording.SUCCEEDED);

		ReceiptAnalysis saved = analyses.findById(attempt.id()).orElseThrow();
		assertThat(saved.getStatus()).isEqualTo(ReceiptAnalysis.Status.SUCCEEDED);
		assertThat(saved.getCoverage()).hasToString("COMPLETE");
		assertThat(saved.getComparisonVersion()).isZero();
		assertThat(saved.getEditVersion()).isZero();
		assertThat(saved.getFinishedAt()).isEqualTo(NOW);
		ReceiptAnalysisResponse.Snapshot initial = details.read(attempt.id(), SnapshotSlot.INITIAL);
		ReceiptAnalysisResponse.Snapshot current = details.read(attempt.id(), SnapshotSlot.CURRENT);
		assertThat(current).isEqualTo(initial);

		// 저장된 최초본은 잠금 뒤 조립한 입력으로 기존 비교기를 다시 실행한 결과와 같다.
		ReceiptComparison expected = ReceiptComparator.compare(valid(json), assemble(scenario));
		assertThat(initial.comparisonItems()).extracting(ReceiptAnalysisResponse.Item::targetKey,
				ReceiptAnalysisResponse.Item::result, ReceiptAnalysisResponse.Item::knownQuantity)
				.containsExactlyElementsOf(expected.items().stream()
						.map(item -> tuple(item.targetKey().hex(), item.result(),
								item.knownQuantity()))
						.toList());
		assertThat(initial.lines()).extracting(ReceiptAnalysisResponse.Line::lineNo,
				ReceiptAnalysisResponse.Line::matchStatus, ReceiptAnalysisResponse.Line::candidateScope)
				.containsExactlyElementsOf(expected.lines().stream()
						.map(line -> tuple(line.lineNo(), line.matchStatus(),
								line.candidateScope()))
						.toList());
		ReceiptAnalysisResponse.Item croffle = initial.comparisonItems().stream()
				.filter(item -> item.menuName().equals("크로플")).findFirst().orElseThrow();
		assertThat(croffle.result()).isEqualTo(ComparisonItem.Result.MATCH);
		assertThat(croffle.receiptQuantity()).isEqualTo(2);
		ReceiptAnalysisResponse.Line first = initial.lines().getFirst();
		assertThat(first.rawText()).isEqualTo("크로플 2");
		assertThat(first.options()).isEmpty();
		assertThat(first.issues()).isEmpty();
		assertThat(first.targetKey()).isEqualTo(croffle.targetKey()).matches("[0-9a-f]{64}");
		assertThat(initial.lines().get(1).temperature()).hasToString("ICE");
	}

	@Test
	void partialCoverageStoresTheSystemLineInBothSlots() {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		byte[] json = extraction("PARTIAL", line("크로플 2", "크로플", null, null, 2, "OPTIONS_UNCLEAR"));

		assertThat(recorder.complete(attempt.id(), attempt.token(), success(json))).isEqualTo(Recording.SUCCEEDED);

		for (SnapshotSlot slot : SnapshotSlot.values()) {
			var lines = details.read(attempt.id(), slot).lines();
			assertThat(lines).extracting(ReceiptAnalysisResponse.Line::lineNo).containsExactly(1, 101);
			assertThat(lines.getFirst().options()).isNull();
			assertThat(lines.getFirst().issues()).hasToString("[OPTIONS_UNCLEAR]");
			assertThat(lines.getLast().source()).hasToString("SYSTEM");
			assertThat(lines.getLast().candidateScope()).hasToString("ALL");
			assertThat(lines.getLast().rawText()).isNull();
		}
		assertThat(analyses.findById(attempt.id()).orElseThrow().getCoverage()).hasToString("PARTIAL");
	}

	@Test
	void recordsFailuresWithoutDetailRows() {
		Scenario scenario = scenario();
		Attempt timeout = running(scenario, 1);
		assertThat(recorder.complete(timeout.id(), timeout.token(),
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT)))
				.isEqualTo(Recording.FAILED);
		Attempt invalid = running(scenario, 1);
		assertThat(recorder.complete(invalid.id(), invalid.token(), success("{\"schemaVersion\":1}".getBytes())))
				.isEqualTo(Recording.FAILED);
		Attempt unreadable = running(scenario, 1);
		assertThat(recorder.complete(unreadable.id(), unreadable.token(), success(extraction("UNREADABLE"))))
				.isEqualTo(Recording.FAILED);

		assertThat(List.of(timeout, invalid, unreadable)).extracting(attempt -> analyses.findById(attempt.id())
				.orElseThrow().getFailureCode()).containsExactly(AnalysisFailureCode.TIMEOUT,
						AnalysisFailureCode.INVALID_RESPONSE, AnalysisFailureCode.IMAGE_UNREADABLE);
		assertThat(data.count("comparison_item") + data.count("analysis_line")).isZero();
		assertThat(analyses.findById(unreadable.id()).orElseThrow().getCoverage()).isNull();
	}

	@Test
	void ignoresResultsWithoutOwnershipAndDuplicateResults() {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);

		assertThat(recorder.complete(attempt.id(), UUID.randomUUID(), success(croffle(2))))
				.isEqualTo(Recording.NOT_OWNER);
		assertThat(recorder.complete(attempt.id(), UUID.randomUUID(),
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT)))
				.isEqualTo(Recording.NOT_OWNER);
		assertThat(statusOf(attempt.id())).isEqualTo(ReceiptAnalysis.Status.RUNNING);
		assertThat(detailRows(attempt.id())).isZero();

		assertThat(recorder.complete(attempt.id(), attempt.token(), success(croffle(2))))
				.isEqualTo(Recording.SUCCEEDED);
		long rows = detailRows(attempt.id());
		// 같은 결과가 다시 도착해도 두 번째 결과를 저장하지 않는다.
		assertThat(recorder.complete(attempt.id(), attempt.token(), success(croffle(3))))
				.isEqualTo(Recording.NOT_OWNER);
		assertThat(recorder.complete(attempt.id(), attempt.token(),
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT)))
				.isEqualTo(Recording.NOT_OWNER);
		assertThat(detailRows(attempt.id())).isEqualTo(rows);
		assertThat(statusOf(attempt.id())).isEqualTo(ReceiptAnalysis.Status.SUCCEEDED);
		assertThat(details.read(attempt.id(), SnapshotSlot.CURRENT).lines().getFirst().quantity()).isEqualTo(2);
	}

	@Test
	void ignoresResultsAfterTheLeaseExpires() {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		CLOCK.advance(Duration.ofSeconds(60));

		assertThat(recorder.complete(attempt.id(), attempt.token(), success(croffle(2))))
				.isEqualTo(Recording.NOT_OWNER);
		assertThat(statusOf(attempt.id())).isEqualTo(ReceiptAnalysis.Status.RUNNING);
		assertThat(detailRows(attempt.id())).isZero();
	}

	@Test
	void doesNotAttachResultsToAnotherRevisionOrAnEndedPurchase() {
		Scenario replaced = scenario();
		Attempt beforeReplacement = running(replaced, 1);
		data.replace(replaced.receiptId());
		assertStaleWithoutRecording(beforeReplacement);

		long confirmedRecruitment = data.purchasingRecruitment(host);
		data.orderItem(data.participation(confirmedRecruitment, host), 101, "크로플", 2);
		Scenario confirmed = new Scenario(confirmedRecruitment, data.receipt(confirmedRecruitment));
		Attempt beforeConfirmation = running(confirmed, 1);
		data.confirmPurchase(confirmedRecruitment);
		assertStaleWithoutRecording(beforeConfirmation);

		Scenario cancelled = scenario();
		Attempt beforeCancellation = running(cancelled, 1);
		jdbc.update("""
				UPDATE recruitment SET status = 'CANCELLED', cancelled_at = ?, cancel_reason = '일정 변경' WHERE id = ?
				""", ReceiptAnalysisTestData.utc(NOW), cancelled.recruitmentId());
		assertStaleWithoutRecording(beforeCancellation);

		long expiredRecruitment = data.purchasingRecruitment(host);
		data.orderItem(data.participation(expiredRecruitment, host), 101, "크로플", 2);
		Scenario expired = new Scenario(expiredRecruitment, data.receipt(expiredRecruitment));
		CLOCK.set(ReceiptAnalysisTestData.FILE_EXPIRES.minusSeconds(30));
		Attempt beforeExpiry = running(expired, 1);
		CLOCK.set(ReceiptAnalysisTestData.FILE_EXPIRES);
		assertStaleWithoutRecording(beforeExpiry);
	}

	private void assertStaleWithoutRecording(Attempt attempt) {
		assertThat(recorder.complete(attempt.id(), attempt.token(), success(croffle(2))))
				.isEqualTo(Recording.STALE);
		assertThat(recorder.complete(attempt.id(), attempt.token(),
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.UNCERTAIN)))
				.isEqualTo(Recording.STALE);
		assertThat(recorder.complete(attempt.id(), attempt.token(), success(extraction("UNREADABLE"))))
				.isEqualTo(Recording.STALE);
		assertThat(analyses.findById(attempt.id()).orElseThrow().getFailureCode()).isNull();
		assertThat(statusOf(attempt.id())).isEqualTo(ReceiptAnalysis.Status.RUNNING);
		assertThat(detailRows(attempt.id())).isZero();
	}

	@Test
	void rollsBackBothSlotsAndTheStateWhenSavingFails() {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		doThrow(new IllegalStateException("저장 실패 주입")).when(details)
				.insert(anyLong(), eq(SnapshotSlot.CURRENT), any());

		assertThatThrownBy(() -> recorder.complete(attempt.id(), attempt.token(), success(croffle(2))))
				.hasMessage("저장 실패 주입");
		assertThat(detailRows(attempt.id())).isZero();
		ReceiptAnalysis unchanged = analyses.findById(attempt.id()).orElseThrow();
		assertThat(unchanged.getStatus()).isEqualTo(ReceiptAnalysis.Status.RUNNING);
		assertThat(unchanged.getCoverage()).isNull();

		reset(details);
		assertThat(recorder.complete(attempt.id(), attempt.token(), success(croffle(2))))
				.isEqualTo(Recording.SUCCEEDED);
		assertThat(details.read(attempt.id(), SnapshotSlot.INITIAL))
				.isEqualTo(details.read(attempt.id(), SnapshotSlot.CURRENT));
	}

	// 8-5a 조회

	@Test
	void receiptAndDetailExposeTheEffectiveSuccess() throws Exception {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		recorder.complete(attempt.id(), attempt.token(), success(croffle(2)));

		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.latestAttempt.analysisId").value(attempt.id()))
				.andExpect(jsonPath("$.latestAttempt.status").value("SUCCEEDED"))
				.andExpect(jsonPath("$.latestAttempt.failureCode").value(nullValue()))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(attempt.id()))
				.andExpect(jsonPath("$.analysisEditable").value(true))
				.andExpect(jsonPath("$.remainingCalls").value(2));
		mvc.perform(get(url(scenario) + "/analyses/" + attempt.id()).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.analysisId").value(attempt.id()))
				.andExpect(jsonPath("$.receiptRevision").value(1))
				.andExpect(jsonPath("$.status").value("SUCCEEDED"))
				.andExpect(jsonPath("$.effective").value(true))
				.andExpect(jsonPath("$.requestedAt").value("2026-12-01T05:00:00Z"))
				.andExpect(jsonPath("$.result.coverage").value("COMPLETE"))
				.andExpect(jsonPath("$.result.comparisonVersion").value(0))
				.andExpect(jsonPath("$.result.editVersion").value(0))
				.andExpect(jsonPath("$.result.initial.lines[0].matchStatus").value("MATCHED"))
				.andExpect(jsonPath("$.result.initial.lines[0].sizeLabel").value(nullValue()))
				.andExpect(jsonPath("$.result.initial.lines[0].review").value(nullValue()))
				.andExpect(jsonPath("$.result.current.comparisonItems[0].kind").value("ORDERED"))
				.andExpect(jsonPath("$.result.current.comparisonItems[0].optionLabels").isArray());

		ReceiptAnalysisResponse response = detail(scenario, attempt);
		List<ReceiptAnalysisResponse.Item> items = response.result().current().comparisonItems();
		// 주문 조합(연결 키 순) 다음 추가 조합 순서다. 이 결과에는 주문 조합만 있다.
		assertThat(items).extracting(ReceiptAnalysisResponse.Item::kind).containsOnly(ComparisonItem.Kind.ORDERED);
		assertThat(items).extracting(ReceiptAnalysisResponse.Item::targetKey).isSorted();
	}

	@Test
	void reanalysisKeepsThePreviousSuccessUntilANewOneSucceeds() throws Exception {
		Scenario scenario = scenario();
		Attempt first = running(scenario, 1);
		recorder.complete(first.id(), first.token(), success(croffle(2)));

		Attempt failing = running(scenario, 1);
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.latestAttempt.analysisId").value(failing.id()))
				.andExpect(jsonPath("$.latestAttempt.status").value("RUNNING"))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(first.id()))
				.andExpect(jsonPath("$.analysisEditable").value(false));
		assertThat(detail(scenario, first).effective()).isTrue();
		assertThat(detail(scenario, failing)).satisfies(response -> {
			assertThat(response.effective()).isFalse();
			assertThat(response.result()).isNull();
		});

		recorder.complete(failing.id(), failing.token(),
				new AnalysisOutcome.Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE, DeliveryEvidence.NOT_SENT));
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.latestAttempt.status").value("FAILED"))
				.andExpect(jsonPath("$.latestAttempt.failureCode").value("PROVIDER_UNAVAILABLE"))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(first.id()))
				.andExpect(jsonPath("$.analysisEditable").value(true));
		mvc.perform(get(url(scenario) + "/analyses/" + failing.id()).with(asActor(host)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.failureCode").value("PROVIDER_UNAVAILABLE"))
				.andExpect(jsonPath("$.result").value(nullValue()));

		Attempt second = running(scenario, 1);
		recorder.complete(second.id(), second.token(), success(croffle(1)));
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.effectiveAnalysisId").value(second.id()));
		assertThat(detail(scenario, first)).satisfies(response -> {
			assertThat(response.status()).isEqualTo(ReceiptAnalysis.Status.SUCCEEDED);
			assertThat(response.effective()).isFalse();
			assertThat(response.result()).isNull();
		});
		// 대체된 성공본의 상세 행은 남아 있다. 지우는 일은 보관 만료 정리가 맡는다.
		assertThat(detailRows(first.id())).isPositive();
	}

	@Test
	void replacementHidesResultsOfThePreviousRevision() throws Exception {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		recorder.complete(attempt.id(), attempt.token(), success(croffle(2)));
		data.replace(scenario.receiptId());

		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.image.revision").value(2))
				.andExpect(jsonPath("$.latestAttempt").value(nullValue()))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(nullValue()))
				.andExpect(jsonPath("$.analysisEditable").value(false));
		mvc.perform(get(url(scenario) + "/analyses/" + attempt.id()).with(asActor(host)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.receiptRevision").value(1))
				.andExpect(jsonPath("$.effective").value(false)).andExpect(jsonPath("$.result").value(nullValue()));
	}

	@Test
	void detailKeepsExistingAccessRules() throws Exception {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		recorder.complete(attempt.id(), attempt.token(), success(croffle(2)));
		String detail = url(scenario) + "/analyses/" + attempt.id();

		mvc.perform(get(detail)).andExpect(status().isUnauthorized());
		mvc.perform(get(detail).with(asActor(participant))).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
		mvc.perform(get(detail).with(asActor(outsider))).andExpect(status().isForbidden());
		mvc.perform(get(url(scenario) + "/analyses/" + (attempt.id() + 1000)).with(asActor(host)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_NOT_FOUND"));
		mvc.perform(get("/api/recruitments/" + (scenario.recruitmentId() + 1000) + "/receipt/analyses/"
				+ attempt.id()).with(asActor(host)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECRUITMENT_NOT_FOUND"));

		// 다른 모집의 담당자는 자기 모집 경로로도 이 분석을 볼 수 없다.
		long otherRecruitment = data.purchasingRecruitment(outsider);
		data.receipt(otherRecruitment);
		mvc.perform(get("/api/recruitments/" + otherRecruitment + "/receipt/analyses/" + attempt.id())
				.with(asActor(outsider)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_NOT_FOUND"));
		long withoutReceipt = data.purchasingRecruitment(outsider);
		mvc.perform(get("/api/recruitments/" + withoutReceipt + "/receipt/analyses/" + attempt.id())
				.with(asActor(outsider)))
				.andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_NOT_FOUND"));
		jdbc.update("UPDATE recruitment SET status = 'CLOSED', purchase_started_at = NULL WHERE id = ?",
				withoutReceipt);
		mvc.perform(get("/api/recruitments/" + withoutReceipt + "/receipt/analyses/" + attempt.id())
				.with(asActor(outsider)))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("PURCHASE_NOT_IN_PROGRESS"));
	}

	@Test
	void confirmedPurchaseKeepsResultsReadableButNotEditable() throws Exception {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		recorder.complete(attempt.id(), attempt.token(), success(croffle(2)));
		data.confirmPurchase(scenario.recruitmentId());

		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.effectiveAnalysisId").value(attempt.id()))
				.andExpect(jsonPath("$.analysisEditable").value(false));
		mvc.perform(get(url(scenario) + "/analyses/" + attempt.id()).with(asActor(host)))
				.andExpect(status().isOk()).andExpect(jsonPath("$.effective").value(true));
	}

	@Test
	void expiredDetailIsGoneAndNoLongerEffective() throws Exception {
		Scenario scenario = scenario();
		Attempt attempt = running(scenario, 1);
		recorder.complete(attempt.id(), attempt.token(), success(croffle(2)));
		CLOCK.set(ReceiptAnalysisTestData.DETAIL_EXPIRES.minusNanos(1000));
		mvc.perform(get(url(scenario) + "/analyses/" + attempt.id()).with(asActor(host)))
				.andExpect(status().isOk());

		CLOCK.set(ReceiptAnalysisTestData.DETAIL_EXPIRES);
		mvc.perform(get(url(scenario) + "/analyses/" + attempt.id()).with(asActor(host)))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_EXPIRED"));
		mvc.perform(get(url(scenario)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.image.availability").value("EXPIRED"))
				.andExpect(jsonPath("$.latestAttempt.analysisId").value(attempt.id()))
				.andExpect(jsonPath("$.effectiveAnalysisId").value(nullValue()))
				.andExpect(jsonPath("$.analysisEditable").value(false));
	}

	private ComparisonInput assemble(Scenario scenario) {
		return transactions.execute(status -> {
			Recruitment recruitment = recruitments.findById(scenario.recruitmentId()).orElseThrow();
			return assembler.assemble(recruitment);
		});
	}

	private ReceiptAnalysisResponse detail(Scenario scenario, Attempt attempt) {
		return queries.detail(host, scenario.recruitmentId(), attempt.id());
	}

	private ReceiptAnalysisResponse.Item item(Scenario scenario, Attempt attempt, String menuName) {
		return detail(scenario, attempt).result().current().comparisonItems().stream()
				.filter(item -> item.menuName().equals(menuName)).findFirst().orElseThrow();
	}

	private static ExtractionValidationResult.Valid valid(byte[] json) {
		return (ExtractionValidationResult.Valid) ReceiptExtractionValidator.validate(json);
	}

	private static Path tempDirectory() {
		try {
			return Files.createTempDirectory("miri-receipt-analysis");
		}
		catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	private record Scenario(long recruitmentId, long receiptId) {
	}

	private record Attempt(long id, UUID token) {
	}

}
