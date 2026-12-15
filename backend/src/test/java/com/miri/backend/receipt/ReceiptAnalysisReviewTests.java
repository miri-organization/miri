package com.miri.backend.receipt;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.extraction;
import static com.miri.backend.receipt.ReceiptAnalysisTestData.line;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.comparison.AnalysisLineResult.MatchStatus;
import com.miri.backend.receipt.comparison.AnalysisLineResult.Source;
import com.miri.backend.receipt.comparison.ComparisonItem.Result;
import com.miri.backend.receipt.domain.ReceiptAnalysis;
import com.miri.backend.receipt.domain.SnapshotSlot;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Item;
import com.miri.backend.receipt.dto.ReceiptAnalysisResponse.Line;
import com.miri.backend.receipt.repository.AnalysisDetailStore;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository;
import com.miri.backend.receipt.service.ReceiptAnalysisQueries;
import com.miri.backend.receipt.service.ReceiptAnalysisRecorder;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 분석 최신본 수정·검토와 AI 활용 구매 확정(Task 8-5b)을 Testcontainers MySQL에서 확인한다. 분석 결과는 실제 LLM 없이
 * {@link ReceiptAnalysisRecorder}에 고정 추출 결과를 넘겨 만든다.
 *
 * <p>기본 상황: 담당자 크로플 1, 참여자 크로플 1·아메리카노 ICE 2. 영수증은 "크로플 2"(일치)와 "ICE 아메리카노 2"(선택 옵션
 * 미표기로 미연결, 아메리카노 확인 불가)다.
 */
@SpringBootTest(properties = "miri.receipt.cleanup-enabled=false")
@Import(TestcontainersConfiguration.class)
class ReceiptAnalysisReviewTests {

	private static final SharedClock CLOCK = new SharedClock();

	private static final Path STORAGE = tempDirectory();

	private static final Object[] ICE = {5001L, "온도", "ICE"};

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private ReceiptAnalysisRecorder recorder;

	@Autowired
	private ReceiptAnalysisRepository analyses;

	@Autowired
	private AnalysisDetailStore details;

	@MockitoSpyBean
	private ReceiptAnalysisQueries queries;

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
		host = fixture.member("review-host@example.com", "reviewhost");
		participant = fixture.member("review-member@example.com", "reviewmember");
		OrderTestData.catalog(jdbc);
	}

	@AfterEach
	void cleanUp() {
		reset(queries);
		data.deleteAll();
		fixture.deleteAll();
	}

	@AfterAll
	static void removeStorage() throws IOException {
		Files.deleteIfExists(STORAGE);
	}

	private Scenario scenario() {
		long recruitment = data.purchasingRecruitment(host);
		long hostCroffle = data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		long member = data.participation(recruitment, participant);
		long memberCroffle = data.orderItem(member, 101, "크로플", 1);
		long americano = data.orderItem(member, 100, "아메리카노", 2, ICE);
		return new Scenario(recruitment, data.receipt(recruitment), hostCroffle, memberCroffle, americano);
	}

	private static byte[] receipt() {
		return extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2),
				line("ICE 아메리카노 2", "아메리카노", "ICE", List.of(), 2));
	}

	/** 실행 중 시도를 만들고 고정 추출 결과로 성공시킨다. */
	private long succeed(Scenario scenario, byte[] json) {
		return succeed(scenario, json, "receipt-v1", "matcher-v1");
	}

	private long succeed(Scenario scenario, byte[] json, String prompt, String matcher) {
		UUID token = UUID.randomUUID();
		ReceiptAnalysis analysis = ReceiptAnalysis.pending(scenario.receiptId(), 1, UUID.randomUUID(),
				ReceiptAnalysis.AnalyzerMode.FAKE, 1, prompt, matcher, CLOCK.instant());
		analysis.claim(token, CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		long id = analyses.save(analysis).getId();
		recorder.complete(id, token, new AnalysisOutcome.Success(json, DeliveryEvidence.NOT_SENT));
		assertThat(analyses.findById(id).orElseThrow().getStatus()).isEqualTo(ReceiptAnalysis.Status.SUCCEEDED);
		return id;
	}

	private String url(Scenario scenario, long analysisId) {
		return "/api/recruitments/" + scenario.recruitmentId() + "/receipt/analyses/" + analysisId;
	}

	private ResultActions lines(Scenario scenario, long analysisId, long version, String... changes) throws Exception {
		return mvc.perform(patch(url(scenario, analysisId) + "/lines").with(asActor(host)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON).content("{\"receiptRevision\":1,\"expectedEditVersion\":"
						+ version + ",\"lines\":[" + String.join(",", changes) + "]}"));
	}

	private ResultActions review(Scenario scenario, long analysisId, long version, String targets, String resolution)
			throws Exception {
		return mvc.perform(patch(url(scenario, analysisId) + "/reviews").with(asActor(host)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON).content("{\"receiptRevision\":1,\"expectedEditVersion\":"
						+ version + ",\"targets\":[" + targets + "],\"resolution\":" + resolution + "}"));
	}

	private ResultActions confirm(Scenario scenario, String body) throws Exception {
		var request = post("/api/recruitments/" + scenario.recruitmentId() + "/purchase/confirm").with(asActor(host))
				.with(csrf().asHeader());
		if (body != null) {
			request.contentType(MediaType.APPLICATION_JSON).content(body);
		}
		return mvc.perform(request);
	}

	private static String aiMode(long analysisId, long comparisonVersion, long editVersion) {
		return "{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":1,\"analysisId\":" + analysisId + ",\"comparisonVersion\":"
				+ comparisonVersion + ",\"editVersion\":" + editVersion + "}";
	}

	/** 줄 수정 객체. 값 문자열은 JSON 표현 그대로 넣는다. */
	private static String change(int lineNo, String name, String temperature, String options, String quantity,
			String match) {
		return "{\"lineNo\":%d,\"normalizedMenuName\":%s,\"temperature\":%s,\"sizeLabel\":null,\"options\":%s,"
				.formatted(lineNo, name, temperature, options) + "\"quantity\":%s,\"match\":%s}".formatted(quantity, match);
	}

	private static String croffle(int quantity) {
		return change(1, "\"크로플\"", "null", "[]", Integer.toString(quantity), "{\"mode\":\"AUTO\"}");
	}

	private static String selectAmericano() {
		return change(2, "\"아메리카노\"", "\"ICE\"", "[]", "2",
				"{\"mode\":\"SELECT\",\"menuId\":100,\"optionIds\":[5001]}");
	}

	private ReceiptAnalysisResponse.Snapshot current(long analysisId) {
		return details.read(analysisId, SnapshotSlot.CURRENT);
	}

	private Item item(long analysisId, String menuName) {
		return current(analysisId).comparisonItems().stream().filter(item -> item.menuName().equals(menuName))
				.findFirst().orElseThrow();
	}

	private Line storedLine(long analysisId, int lineNo) {
		return current(analysisId).lines().stream().filter(line -> line.lineNo() == lineNo).findFirst().orElseThrow();
	}

	private ReceiptAnalysis analysis(long id) {
		return analyses.findById(id).orElseThrow();
	}

	private long rows(long analysisId, String table, String slot) {
		return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE analysis_id = ? AND snapshot_slot = ?",
				Long.class, analysisId, slot);
	}

	private static String lineTarget(int lineNo) {
		return "{\"type\":\"LINE\",\"lineNo\":" + lineNo + "}";
	}

	private static String itemTarget(Item item) {
		return "{\"type\":\"COMPARISON\",\"targetKey\":\"" + item.targetKey() + "\"}";
	}

	private static String note(String text) {
		return "{\"type\":\"NOTE\",\"note\":\"" + text + "\"}";
	}

	/** 실제 구매 수량을 기록한다. 부족분이면 사유도 기록한다(V6 CHECK). */
	private void actual(long orderItemId, int quantity, String reason) {
		jdbc.update("UPDATE order_item SET actual_quantity = ?, shortage_reason = ? WHERE id = ?", quantity, reason,
				orderItemId);
	}

	private void purchasedAsOrdered(Scenario scenario) {
		actual(scenario.hostCroffle(), 1, null);
		actual(scenario.memberCroffle(), 1, null);
		actual(scenario.americano(), 2, null);
	}

	private Summary summary(Scenario scenario) {
		return jdbc.queryForObject("SELECT status, confirm_path, analysis_usage FROM recruitment WHERE id = ?",
				(row, n) -> new Summary(row.getString(1), row.getString(2), row.getString(3)), scenario.recruitmentId());
	}

	// 줄 수정

	@Test
	void editRecomparesOnlyTheCurrentSnapshot() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		ReceiptAnalysisResponse.Snapshot initial = details.read(id, SnapshotSlot.INITIAL);
		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.UNKNOWN);

		lines(scenario, id, 0, selectAmericano()).andExpect(status().isOk())
				.andExpect(jsonPath("$.result.comparisonVersion").value(1))
				.andExpect(jsonPath("$.result.editVersion").value(1))
				.andExpect(jsonPath("$.result.current.lines[1].source").value("HOST"))
				.andExpect(jsonPath("$.result.current.lines[1].matchStatus").value("MATCHED"));

		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.MATCH);
		assertThat(storedLine(id, 2).rawText()).isEqualTo("ICE 아메리카노 2");
		assertThat(details.read(id, SnapshotSlot.INITIAL)).isEqualTo(initial);

		// 두 번 수정해도 최신본은 한 벌이다.
		lines(scenario, id, 1, croffle(1)).andExpect(status().isOk());
		assertThat(item(id, "크로플").result()).isEqualTo(Result.MISMATCH);
		assertThat(item(id, "크로플").receiptQuantity()).isEqualTo(1L);
		assertThat(storedLine(id, 2).source()).isEqualTo(Source.HOST);
		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.MATCH);
		assertThat(rows(id, "analysis_line", "CURRENT")).isEqualTo(2);
		assertThat(rows(id, "comparison_item", "CURRENT")).isEqualTo(2);
		assertThat(details.read(id, SnapshotSlot.INITIAL)).isEqualTo(initial);
		assertThat(analysis(id).getComparisonVersion()).isEqualTo(2);
		assertThat(analysis(id).getEditVersion()).isEqualTo(2);
	}

	@Test
	void sameValuesKeepTheVersions() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());

		lines(scenario, id, 0, croffle(2), change(2, "\"아메리카노\"", "\"ICE\"", "[]", "2", "{\"mode\":\"AUTO\"}"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.result.editVersion").value(0));

		assertThat(storedLine(id, 1).source()).isEqualTo(Source.MODEL);
		assertThat(analysis(id).getComparisonVersion()).isZero();
	}

	@Test
	void excludesAndUnlinksLines() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());

		lines(scenario, id, 0, change(2, "\"아메리카노\"", "\"ICE\"", "[]", "2", "{\"mode\":\"EXCLUDE\"}"))
				.andExpect(status().isOk());
		assertThat(storedLine(id, 2).matchStatus()).isEqualTo(MatchStatus.EXCLUDED);
		// 제외한 줄은 집계하지 않는다. 다른 불확실성이 없으므로 아메리카노는 영수증 0잔으로 확정된다.
		assertThat(item(id, "아메리카노").receiptQuantity()).isZero();
		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.MISMATCH);

		lines(scenario, id, 1, change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"UNRESOLVED\"}"))
				.andExpect(status().isOk());
		assertThat(storedLine(id, 1).matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
		assertThat(storedLine(id, 1).candidateKeys()).containsExactly(item(id, "크로플").targetKey());
		assertThat(item(id, "크로플").result()).isEqualTo(Result.UNKNOWN);
	}

	@Test
	void rejectsInvalidLineEdits() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, extraction("PARTIAL", line("크로플 2", "크로플", null, List.of(), 2)));

		// 다른 메뉴의 옵션, 판매 중단 메뉴, 없는 줄, 판독 누락 줄은 대상 오류다.
		for (String invalid : List.of(
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"SELECT\",\"menuId\":101,\"optionIds\":[5001]}"),
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"SELECT\",\"menuId\":102,\"optionIds\":[]}"),
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"SELECT\",\"menuId\":200,\"optionIds\":[]}"),
				change(7, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"AUTO\"}"),
				change(101, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"AUTO\"}"))) {
			lines(scenario, id, 0, invalid).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		}
		// 형식 오류
		for (String invalid : List.of(croffle(2) + "," + croffle(1),
				change(1, "\"크로플\"", "null", "[]", "0", "{\"mode\":\"AUTO\"}"),
				change(1, "\"크로플\"", "null", "[]", "\"2\"", "{\"mode\":\"AUTO\"}"),
				change(1, "\"  \"", "null", "[]", "2", "{\"mode\":\"AUTO\"}"),
				change(1, "\"크로플\"", "\"WARM\"", "[]", "2", "{\"mode\":\"AUTO\"}"),
				change(1, "\"크로플\"", "0", "[]", "2", "{\"mode\":\"AUTO\"}"),
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"GUESS\"}"),
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"AUTO\",\"menuId\":1}"),
				change(1, "\"크로플\"", "null", "[]", "2", "{\"mode\":\"SELECT\",\"menuId\":101}"),
				change(1, "\"크로플\"", "null", "[]", "2",
						"{\"mode\":\"SELECT\",\"menuId\":100,\"optionIds\":[5001,5001]}"),
				"{\"lineNo\":1,\"normalizedMenuName\":\"크로플\",\"temperature\":null,\"options\":[],\"quantity\":2,"
						+ "\"match\":{\"mode\":\"AUTO\"}}")) {
			lines(scenario, id, 0, invalid).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
		}
		lines(scenario, id, 0).andExpect(status().isBadRequest());
		assertThat(analysis(id).getEditVersion()).isZero();
	}

	@Test
	void checksRevisionVersionAndEffectiveness() throws Exception {
		Scenario scenario = scenario();
		long older = succeed(scenario, receipt());
		lines(scenario, older, 1, croffle(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_EDIT_CONFLICT"));
		mvc.perform(patch(url(scenario, older) + "/lines").with(asActor(host)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptRevision\":2,\"expectedEditVersion\":0,\"lines\":[" + croffle(1) + "]}"))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECEIPT_REVISION_CONFLICT"));
		mvc.perform(patch(url(scenario, older) + "/lines").with(asActor(participant)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptRevision\":1,\"expectedEditVersion\":0,\"lines\":[" + croffle(1) + "]}"))
				.andExpect(status().isForbidden());

		long newer = succeed(scenario, receipt());
		lines(scenario, older, 0, croffle(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_NOT_EFFECTIVE"));

		// 같은 리비전의 재분석 중에는 이전 성공본을 볼 수 있지만 수정·검토는 409다.
		ReceiptAnalysis active = ReceiptAnalysis.pending(scenario.receiptId(), 1, UUID.randomUUID(),
				ReceiptAnalysis.AnalyzerMode.FAKE, 1, "receipt-v1", "matcher-v1", CLOCK.instant());
		analyses.save(active);
		lines(scenario, newer, 0, croffle(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_IN_PROGRESS"));
		review(scenario, newer, 0, lineTarget(2), note("확인")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_IN_PROGRESS"));
		mvc.perform(get(url(scenario, newer)).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.effective").value(true));

		jdbc.update("DELETE FROM receipt_analysis WHERE id = ?", active.getId());
		data.confirmPurchase(scenario.recruitmentId());
		lines(scenario, newer, 0, croffle(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PURCHASE_NOT_IN_PROGRESS"));
	}

	@Test
	void failedEditRollsBackTheWholeRewrite() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		ReceiptAnalysisResponse.Snapshot before = current(id);
		doThrow(new IllegalStateException("응답 조립 실패 주입")).doCallRealMethod().when(queries)
				.detail(anyLong(), anyLong(), anyLong());

		lines(scenario, id, 0, selectAmericano()).andExpect(status().isInternalServerError());

		assertThat(current(id)).isEqualTo(before);
		assertThat(analysis(id).getEditVersion()).isZero();
		assertThat(analysis(id).getComparisonVersion()).isZero();
	}

	@Test
	void concurrentEditsWithTheSameVersionLeaveOneWinner() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());

		List<Integer> statuses = concurrently(
				() -> lines(scenario, id, 0, croffle(1)).andReturn().getResponse().getStatus(),
				() -> lines(scenario, id, 0, selectAmericano()).andReturn().getResponse().getStatus());

		assertThat(statuses).containsExactlyInAnyOrder(200, 409);
		assertThat(analysis(id).getEditVersion()).isEqualTo(1);
		assertThat(rows(id, "analysis_line", "CURRENT")).isEqualTo(2);
	}

	// 검토

	@Test
	void reviewsOnlyExplainableTargetsAndBumpsOnlyTheEditVersion() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		Item americano = item(id, "아메리카노");
		Item croffle = item(id, "크로플");

		review(scenario, id, 0, itemTarget(croffle), note("일치")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		review(scenario, id, 0, lineTarget(1), note("연결됨")).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		for (String invalid : List.of("\"\"", "\"   \"", "\"" + "가".repeat(501) + "\"")) {
			review(scenario, id, 0, lineTarget(2), "{\"type\":\"NOTE\",\"note\":" + invalid + "}")
					.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
		}
		review(scenario, id, 0, lineTarget(2) + "," + lineTarget(2), "null").andExpect(status().isBadRequest());
		review(scenario, id, 0, lineTarget(2) + "," + itemTarget(americano), note("둘")).andExpect(status().isBadRequest());
		review(scenario, id, 0, lineTarget(2), "{\"type\":\"GROUP_NOTE\",\"note\":\"하나\"}")
				.andExpect(status().isBadRequest());
		review(scenario, id, 0, lineTarget(2), "{\"type\":\"NOTE\",\"note\":\"x\",\"extra\":1}")
				.andExpect(status().isBadRequest());
		mvc.perform(patch(url(scenario, id) + "/reviews").with(asActor(host)).with(csrf().asHeader())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"receiptRevision\":1,\"expectedEditVersion\":0,\"targets\":[" + lineTarget(2) + "]}"))
				.andExpect(status().isBadRequest());

		review(scenario, id, 0, lineTarget(2), note("  옵션 표기가 없음  ")).andExpect(status().isOk())
				.andExpect(jsonPath("$.result.editVersion").value(1))
				.andExpect(jsonPath("$.result.comparisonVersion").value(0))
				.andExpect(jsonPath("$.result.current.lines[1].review.type").value("NOTE"))
				.andExpect(jsonPath("$.result.current.lines[1].review.note").value("옵션 표기가 없음"));
		// 같은 검토는 버전을 올리지 않는다.
		review(scenario, id, 1, lineTarget(2), note("옵션 표기가 없음")).andExpect(status().isOk())
				.andExpect(jsonPath("$.result.editVersion").value(1));
		assertThat(details.read(id, SnapshotSlot.INITIAL).lines().get(1).review()).isNull();

		review(scenario, id, 1, lineTarget(2), "null").andExpect(status().isOk())
				.andExpect(jsonPath("$.result.editVersion").value(2));
		assertThat(storedLine(id, 2).review()).isNull();
		assertThat(storedLine(id, 2).reviewedAt()).isNull();
	}

	@Test
	void groupNotesShareOneServerIdAndOnlyChangedTargetsLoseTheirReview() throws Exception {
		Scenario scenario = scenario();
		// PARTIAL은 101번 판독 누락 줄로 모든 주문 조합을 확인 불가로 만든다.
		long id = succeed(scenario, extraction("PARTIAL", line("크로플 2", "크로플", null, List.of(), 2),
				line("ICE 아메리카노 2", "아메리카노", "ICE", List.of(), 2)));
		Item croffle = item(id, "크로플");
		Item americano = item(id, "아메리카노");
		assertThat(List.of(croffle.result(), americano.result())).containsOnly(Result.UNKNOWN);

		review(scenario, id, 0, itemTarget(croffle) + "," + lineTarget(101), "{\"type\":\"GROUP_NOTE\",\"note\":\"잘림\"}")
				.andExpect(status().isOk());
		JsonNode croffleReview = item(id, "크로플").review();
		assertThat(croffleReview.path("groupId").asString()).isEqualTo(storedLine(id, 101).review().path("groupId").asString());
		UUID.fromString(croffleReview.path("groupId").asString());
		review(scenario, id, 1, itemTarget(americano), note("옵션 미표기")).andExpect(status().isOk());

		// 크로플 줄만 바꾸면 크로플 항목의 검토만 풀린다. 같은 그룹의 판독 누락 줄과 아메리카노 검토는 남는다.
		lines(scenario, id, 2, croffle(1)).andExpect(status().isOk());

		assertThat(item(id, "크로플").review()).isNull();
		assertThat(storedLine(id, 101).review()).isNotNull();
		assertThat(item(id, "아메리카노").review()).isNotNull();
		assertThat(storedLine(id, 2).review()).isNull();
	}

	// 구매 확정

	@ParameterizedTest
	@ValueSource(strings = {"아메리카노(ICE) 2\nㄴ1샷 1", "아메리카노(ICE) 2\n+1샷\nㄴ1샷 2",
			"아메리카노(ICE) 2잔 +1샷 수량: 1개", "아메리카노(ICE) 2잔 +1샷 수량1개",
			"아메리카노(ICE) 2잔 +1샷 수량: 01개", "아메리카노(ICE) 2잔 +1샷 수량: 0개",
			"아메리카노(ICE) 2잔 +1샷 수량=-1개"})
	void paidOptionConflictBlocksConfirmationUntilReviewed(String raw) throws Exception {
		var scenario = scenario();
		// 단일 선택 그룹으로 만들어 옵션 불일치 외에는 주문 조합이 하나로 확정되게 한다.
		jdbc.update("UPDATE menu_option_group SET max_select = 1 WHERE id = 1001");
		jdbc.update("INSERT INTO order_item_option (order_item_id, menu_option_id, group_name, option_name, extra_price)"
				+ " VALUES (?, 5010, '샷 추가', '1샷', 500)", scenario.americano());
		var json = extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2),
				line(raw, "아메리카노", "ICE", List.of("1샷"), 2));
		long id = succeed(scenario, json, "receipt-v4-paik", "matcher-v3");
		purchasedAsOrdered(scenario);

		assertThat(storedLine(id, 2).matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.UNKNOWN);
		assertThat(item(id, "크로플").result()).isEqualTo(Result.MATCH);
		confirm(scenario, aiMode(id, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVIEW_REQUIRED"));
		assertThat(summary(scenario)).isEqualTo(new Summary("PURCHASING", null, null));
	}

	@Test
	void megaMissingPaidShotRequiresReviewBeforeAiConfirmation() throws Exception {
		var scenario = scenario();
		// 테스트 카탈로그의 샷 그룹을 메가 0002와 같은 0..1 선택지로 한정한다.
		jdbc.update("UPDATE menu_option_group SET max_select = 1 WHERE id = 1001");
		jdbc.update("DELETE FROM menu_option WHERE id = 5012");
		jdbc.update("UPDATE menu_option SET name = '샷 추가' WHERE id = 5010");
		jdbc.update("UPDATE menu_option SET name = '2샷 추가' WHERE id = 5011");
		jdbc.update("INSERT INTO order_item_option (order_item_id, menu_option_id, group_name, option_name, extra_price)"
				+ " VALUES (?, 5010, '샷 추가', '샷 추가', 500)", scenario.americano());
		var raw = "[포장](ICE)아메리카노\n2,000 2 0 4,000";
		var json = extraction("COMPLETE", line("크로플 2", "크로플", null, List.of(), 2),
				line(raw, "아메리카노", "ICE", List.of(), 2));
		long id = succeed(scenario, json, "receipt-v4-mega", "matcher-v4");
		purchasedAsOrdered(scenario);
		assertThat(storedLine(id, 2).rawText()).isEqualTo(raw);
		assertThat(storedLine(id, 2).matchStatus()).isEqualTo(MatchStatus.UNRESOLVED);
		assertThat(item(id, "아메리카노").result()).isEqualTo(Result.UNKNOWN);
		confirm(scenario, aiMode(id, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVIEW_REQUIRED"));
		review(scenario, id, 0, lineTarget(2) + "," + itemTarget(item(id, "아메리카노")),
				"{\"type\":\"GROUP_NOTE\",\"note\":\"샷 추가 여부 직접 확인\"}").andExpect(status().isOk());
		confirm(scenario, aiMode(id, 0, 1)).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PURCHASE_CONFIRMED"));
	}

	@Test
	void aiAssistedConfirmRequiresReviewsAndRecordsUsage() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		purchasedAsOrdered(scenario);

		confirm(scenario, aiMode(id, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVIEW_REQUIRED"));
		assertThat(summary(scenario)).isEqualTo(new Summary("PURCHASING", null, null));

		review(scenario, id, 0, lineTarget(2) + "," + itemTarget(item(id, "아메리카노")),
				"{\"type\":\"GROUP_NOTE\",\"note\":\"옵션 표기 없음\"}").andExpect(status().isOk());
		confirm(scenario, aiMode(id, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_EDIT_CONFLICT"));
		confirm(scenario, "{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":2,\"analysisId\":" + id
				+ ",\"comparisonVersion\":0,\"editVersion\":1}").andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVISION_CONFLICT"));

		confirm(scenario, aiMode(id, 0, 1)).andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("PURCHASE_CONFIRMED"))
				.andExpect(jsonPath("$.confirmPath").value("AI_ASSISTED"))
				.andExpect(jsonPath("$.analysisUsage").value("USED"));

		assertThat(summary(scenario)).isEqualTo(new Summary("PURCHASE_CONFIRMED", "AI_ASSISTED", "USED"));
		assertThat(analysis(id).getUsedAt()).isEqualTo(ReceiptAnalysisTestData.NOW);
		// 참여자는 확정 후 활용 여부만 본다.
		mvc.perform(get("/api/recruitments/" + scenario.recruitmentId() + "/participations/me")
				.with(asActor(participant))).andExpect(status().isOk())
				.andExpect(jsonPath("$.purchase.analysisUsage").value("USED"));
		// 확정 후에는 수정·검토할 수 없다.
		lines(scenario, id, 1, croffle(1)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PURCHASE_NOT_IN_PROGRESS"));
	}

	@Test
	void existingPurchaseConditionsComeBeforeAnalysisConditions() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());

		confirm(scenario, aiMode(id, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ACTUAL_QUANTITY_UNCONFIRMED"));
	}

	@Test
	void shortageReviewsAreRecheckedAtConfirmation() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		lines(scenario, id, 0, croffle(1), selectAmericano()).andExpect(status().isOk());
		Item croffle = item(id, "크로플");
		assertThat(croffle.receiptQuantity()).isEqualTo(1L);
		actual(scenario.hostCroffle(), 1, null);
		actual(scenario.americano(), 2, null);

		// 실제 구매 수량을 기록하기 전, 다른 조합의 품목, 부족분과 맞지 않는 설명은 거절한다.
		review(scenario, id, 1, itemTarget(croffle), shortage(scenario.memberCroffle()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		actual(scenario.memberCroffle(), 0, "품절");
		review(scenario, id, 1, itemTarget(croffle), shortage(scenario.americano()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		review(scenario, id, 1, itemTarget(croffle), shortage(scenario.hostCroffle()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		review(scenario, id, 1, lineTarget(1), shortage(scenario.memberCroffle())).andExpect(status().isBadRequest());

		review(scenario, id, 1, itemTarget(croffle), shortage(scenario.memberCroffle())).andExpect(status().isOk())
				.andExpect(jsonPath("$.result.current.comparisonItems[?(@.menuName=='크로플')].review.items[0].shortageReason")
						.value("품절"));

		// 검토 뒤 미구매 사유가 바뀌면 AI 활용 확정은 다시 검토를 요구한다.
		actual(scenario.memberCroffle(), 0, "재료 소진");
		confirm(scenario, aiMode(id, 1, 2)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVIEW_REQUIRED"));
		review(scenario, id, 2, itemTarget(croffle), shortage(scenario.memberCroffle())).andExpect(status().isOk());
		confirm(scenario, aiMode(id, 1, 3)).andExpect(status().isOk());
		assertThat(summary(scenario)).isEqualTo(new Summary("PURCHASE_CONFIRMED", "AI_ASSISTED", "USED"));
	}

	/** 독립 검증 P1: 고르지 않은 같은 조합 구매 대상의 실제 수량이 검토 뒤 바뀌면 AI 활용 확정을 막는다. */
	@Test
	void shortageReviewsAreRecheckedAgainstEveryTargetOfTheCombination() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		lines(scenario, id, 0, croffle(1), selectAmericano()).andExpect(status().isOk());
		Item croffle = item(id, "크로플");
		actual(scenario.memberCroffle(), 0, "품절");
		actual(scenario.americano(), 2, null);
		actual(scenario.hostCroffle(), 1, null);
		review(scenario, id, 1, itemTarget(croffle), shortage(scenario.memberCroffle())).andExpect(status().isOk());

		// 검토 뒤 고르지 않은 품목의 실제 수량이 바뀌었다. 고른 품목의 근거는 그대로지만 조합 전체의 근거가 달라졌다.
		actual(scenario.hostCroffle(), 0, "품절");
		confirm(scenario, aiMode(id, 1, 2)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_REVIEW_REQUIRED"));
		assertThat(summary(scenario)).isEqualTo(new Summary("PURCHASING", null, null));
		assertThat(analysis(id).getUsedAt()).isNull();
		// 검토 근거에는 같은 조합 구매 대상 전체의 주문·실제 수량이 남아 있다.
		assertThat(item(id, "크로플").review().path("targets").size()).isEqualTo(2);
		// 이제 미구매 합(2)이 부족분(1)과 달라 같은 설명으로는 다시 검토할 수도 없다. 수동 확정은 된다.
		review(scenario, id, 2, itemTarget(croffle), shortage(scenario.memberCroffle()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		review(scenario, id, 2, itemTarget(croffle), shortage(scenario.memberCroffle(), scenario.hostCroffle()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		// 같은 조합의 다른 구매 대상(담당자 크로플)의 실제 수량이 없으면 근거가 불완전하다.
		actual(scenario.hostCroffle(), 1, null);
		jdbc.update("UPDATE order_item SET actual_quantity = NULL WHERE id = ?", scenario.hostCroffle());
		review(scenario, id, 2, itemTarget(croffle), shortage(scenario.memberCroffle()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_TARGET"));
		actual(scenario.hostCroffle(), 0, "품절");
		confirm(scenario, null).andExpect(status().isOk()).andExpect(jsonPath("$.analysisUsage").value("NOT_USED"));
	}

	private static String shortage(long... orderItemIds) {
		StringBuilder ids = new StringBuilder();
		for (long id : orderItemIds) {
			ids.append(ids.isEmpty() ? "" : ",").append(id);
		}
		return "{\"type\":\"SHORTAGE\",\"orderItemIds\":[" + ids + "]}";
	}

	@Test
	void manualConfirmKeepsWorkingAndRecordsUsage() throws Exception {
		Scenario noReceipt = scenarioWithoutReceipt();
		purchasedAsOrdered(noReceipt);
		confirm(noReceipt, null).andExpect(status().isOk()).andExpect(jsonPath("$.confirmPath").value("MANUAL"))
				.andExpect(jsonPath("$.analysisUsage").value("NO_RECEIPT"));
		mvc.perform(get("/api/recruitments/" + noReceipt.recruitmentId() + "/participations/me")
				.with(asActor(participant))).andExpect(jsonPath("$.purchase.analysisUsage").value("NO_RECEIPT"));

		// 분석이 실패해도 수동 확정은 된다. 명시적 수동 모드도 같다.
		Scenario failed = scenario();
		ReceiptAnalysis attempt = ReceiptAnalysis.pending(failed.receiptId(), 1, UUID.randomUUID(),
				ReceiptAnalysis.AnalyzerMode.FAKE, 1, "receipt-v1", "matcher-v1", CLOCK.instant());
		UUID token = UUID.randomUUID();
		attempt.claim(token, CLOCK.instant(), CLOCK.instant().plusSeconds(60));
		long attemptId = analyses.save(attempt).getId();
		recorder.complete(attemptId, token,
				new AnalysisOutcome.Failure(AnalysisFailureCode.TIMEOUT, DeliveryEvidence.NOT_SENT));
		purchasedAsOrdered(failed);
		for (String invalid : List.of("{}", "{\"mode\":\"AUTO\"}", "{\"mode\":\"MANUAL\",\"analysisId\":1}",
				"{\"mode\":\"manual\"}", "{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":1}",
				"{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":1,\"analysisId\":0,\"comparisonVersion\":0,\"editVersion\":0}",
				"{\"mode\":\"AI_ASSISTED\",\"receiptRevision\":\"1\",\"analysisId\":1,\"comparisonVersion\":0,\"editVersion\":0}",
				"{\"mode\":\"MANUAL\",\"mode\":\"MANUAL\"}", "[]")) {
			confirm(failed, invalid).andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("INVALID_INPUT"));
		}
		confirm(failed, aiMode(attemptId, 0, 0)).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_ANALYSIS_NOT_EFFECTIVE"));
		confirm(failed, "{\"mode\":\"MANUAL\"}").andExpect(status().isOk())
				.andExpect(jsonPath("$.confirmPath").value("MANUAL"))
				.andExpect(jsonPath("$.analysisUsage").value("NOT_USED"));
		assertThat(analysis(attemptId).getUsedAt()).isNull();
	}

	@Test
	void manualConfirmDoesNotUseAnEffectiveAnalysis() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		purchasedAsOrdered(scenario);

		confirm(scenario, null).andExpect(status().isOk()).andExpect(jsonPath("$.analysisUsage").value("NOT_USED"));

		assertThat(analysis(id).getUsedAt()).isNull();
	}

	@Test
	void editAndConfirmRaceIsSerializedByTheRecruitmentLock() throws Exception {
		Scenario scenario = scenario();
		long id = succeed(scenario, receipt());
		lines(scenario, id, 0, selectAmericano()).andExpect(status().isOk());
		purchasedAsOrdered(scenario);

		List<String> codes = concurrently(
				() -> outcome(lines(scenario, id, 1, croffle(1))),
				() -> outcome(confirm(scenario, aiMode(id, 1, 1))));

		// 수정이 먼저면 확정은 버전 충돌, 확정이 먼저면 수정은 구매 종료로 끝난다.
		assertThat(codes).isIn(List.of("200", "RECEIPT_EDIT_CONFLICT"), List.of("PURCHASE_NOT_IN_PROGRESS", "200"));
		Summary summary = summary(scenario);
		if (codes.get(1).equals("200")) {
			assertThat(summary).isEqualTo(new Summary("PURCHASE_CONFIRMED", "AI_ASSISTED", "USED"));
			assertThat(analysis(id).getEditVersion()).isEqualTo(1);
		} else {
			assertThat(summary.status()).isEqualTo("PURCHASING");
			assertThat(analysis(id).getUsedAt()).isNull();
		}
	}

	private Scenario scenarioWithoutReceipt() {
		long recruitment = data.purchasingRecruitment(host);
		long hostCroffle = data.orderItem(data.participation(recruitment, host), 101, "크로플", 1);
		long member = data.participation(recruitment, participant);
		long memberCroffle = data.orderItem(member, 101, "크로플", 1);
		long americano = data.orderItem(member, 100, "아메리카노", 2, ICE);
		return new Scenario(recruitment, 0, hostCroffle, memberCroffle, americano);
	}

	private static String outcome(ResultActions result) throws Exception {
		var response = result.andReturn().getResponse();
		if (response.getStatus() == 200) {
			return "200";
		}
		return JSON.readTree(response.getContentAsString()).path("code").asString();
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
			return Files.createTempDirectory("miri-receipt-review");
		} catch (IOException failure) {
			throw new IllegalStateException(failure);
		}
	}

	private record Scenario(long recruitmentId, long receiptId, long hostCroffle, long memberCroffle,
			long americano) {
	}

	private record Summary(String status, String confirmPath, String analysisUsage) {
	}

}
