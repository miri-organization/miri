package com.miri.backend.receipt;

import static com.miri.backend.ExpectedActorRequests.asActor;
import static com.miri.backend.ExpectedActorRequests.authenticatedMember;
import static com.miri.backend.ExpectedActorRequests.expectActor;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.zip.CRC32;

import javax.imageio.ImageIO;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.WebApplicationContext;
import org.testcontainers.mysql.MySQLContainer;

import com.miri.backend.BackendApplication;
import com.miri.backend.TestcontainersConfiguration;
import com.miri.backend.global.security.ActorBinding;
import com.miri.backend.participation.OrderTestData;
import com.miri.backend.receipt.service.ReceiptImageCleanup;
import com.miri.backend.receipt.service.ReceiptImageService;
import com.miri.backend.receipt.service.ReceiptImageTransactions;
import com.miri.backend.receipt.storage.LocalReceiptImageStorage;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;
import com.miri.backend.receipt.storage.ReceiptImageValidator;
import com.miri.backend.recruitment.RecruitmentFixture;
import com.miri.backend.recruitment.SharedClock;
import com.jayway.jsonpath.JsonPath;

@SpringBootTest(properties = "miri.receipt.cleanup-enabled=false")
@Import(TestcontainersConfiguration.class)
class ReceiptImageApiTests {

	private static final SharedClock CLOCK = new SharedClock();
	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");
	private static final Path STORAGE = tempDirectory();

	@TestBean
	private Clock clock;

	@Autowired
	private WebApplicationContext context;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private MySQLContainer mysql;

	@Autowired
	private ReceiptImageTransactions transactions;

	@MockitoSpyBean
	private ReceiptImageValidator validator;

	@Autowired
	private ReceiptImageCleanup cleanup;

	@MockitoSpyBean
	private LocalReceiptImageStorage storage;

	@MockitoBean(name = "receiptImageProcessingPermits")
	private Semaphore processingPermits;

	private RecruitmentFixture fixture;
	private MockMvc mvc;
	private long host;
	private long other;
	private long recruitment;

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
		// 기존 DB 경합 테스트는 두 요청이 이미지 처리를 지나도록 한다.
		useProcessingPermits(new Semaphore(2));
		fixture = new RecruitmentFixture(jdbc);
		mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
		host = fixture.member("receipt-host@example.com", "receipthost");
		other = fixture.member("receipt-viewer@example.com", "receiptviewer");
		OrderTestData.catalog(jdbc);
		recruitment = createPurchasingRecruitment(host);
	}

	private long createPurchasingRecruitment(long owner) {
		jdbc.update("""
				INSERT INTO recruitment (host_id, cafe_id, title, pickup_place, deadline_at, expected_return_at,
				  max_quantity, ordered_quantity, status, closed_at, purchase_started_at, created_at, updated_at)
				VALUES (?, ?, '영수증 테스트', '도서관', '2026-12-01 04:00:00', '2026-12-01 08:00:00',
				  10, 0, 'PURCHASING', '2026-12-01 04:00:00', '2026-12-01 04:10:00',
				  '2026-12-01 03:00:00', '2026-12-01 04:10:00')
				""", owner, OrderTestData.CAFE);
		return jdbc.queryForObject("SELECT id FROM recruitment WHERE host_id = ?", Long.class, owner);
	}

	private void useProcessingPermits(Semaphore permits) {
		doAnswer(invocation -> permits.tryAcquire()).when(processingPermits).tryAcquire();
		doAnswer(invocation -> {
			permits.release();
			return null;
		}).when(processingPermits).release();
	}

	@AfterEach
	void cleanUp() throws IOException {
		jdbc.update("DELETE FROM receipt_image");
		jdbc.update("DELETE FROM receipt");
		fixture.deleteAll();
		try (var files = Files.list(STORAGE)) {
			for (Path path : files.filter(Files::isRegularFile).toList()) {
				Files.deleteIfExists(path);
			}
		}
	}

	@AfterAll
	static void removeStorageDirectory() throws IOException {
		Files.deleteIfExists(STORAGE);
	}

	@Test
	void emptyReceiptHasNoImagesOrAnalysis() throws Exception {
		mvc.perform(get(url()).with(asActor(host)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.lastRevision").value(0))
				.andExpect(jsonPath("$.image").value(org.hamcrest.Matchers.nullValue()))
				.andExpect(jsonPath("$.remainingCalls").value(2));
	}

	@Test
	void returnsBusyWithoutWritingAFileOrRowsWhenImageProcessingIsFull() throws Exception {
		var permits = new Semaphore(1);
		assertThat(permits.tryAcquire()).isTrue();
		useProcessingPermits(permits);
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("RECEIPT_IMAGE_PROCESSING_BUSY"));
		verify(processingPermits).tryAcquire();
		verify(processingPermits, never()).release();
		verifyNoInteractions(storage);
		assertThat(countImages()).isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM receipt", Long.class)).isZero();
		try (var files = Files.list(STORAGE)) {
			assertThat(files.toList()).isEmpty();
		}
	}

	@Test
	void differentRecruitmentsShareProcessingLimitAndCompletedReplayBypassesIt() throws Exception {
		byte[] png = image("png");
		UUID originalKey = UUID.randomUUID();
		var original = register(0, originalKey, png).andExpect(status().isCreated()).andReturn().getResponse();
		long otherRecruitment = createPurchasingRecruitment(other);
		String otherUrl = "/api/recruitments/" + otherRecruitment + "/receipt";
		clearInvocations(processingPermits, storage);

		var permits = new Semaphore(1);
		useProcessingPermits(permits);
		var pauseFirst = new AtomicBoolean(true);
		var acquired = new CountDownLatch(1);
		var continueProcessing = new CountDownLatch(1);
		doAnswer(invocation -> {
			assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
			boolean entered = permits.tryAcquire();
			if (entered && pauseFirst.getAndSet(false)) {
				acquired.countDown();
				assertThat(continueProcessing.await(10, TimeUnit.SECONDS)).isTrue();
			}
			return entered;
		}).when(processingPermits).tryAcquire();

		try (var executor = Executors.newSingleThreadExecutor()) {
			var replacement = executor.submit(() -> register(1, UUID.randomUUID(), png));
			try {
				assertThat(acquired.await(10, TimeUnit.SECONDS)).isTrue();
				mvc.perform(upload(otherUrl, 0, UUID.randomUUID(), png).with(asActor(other)).with(csrf().asHeader()))
						.andExpect(status().isServiceUnavailable())
						.andExpect(jsonPath("$.code").value("RECEIPT_IMAGE_PROCESSING_BUSY"));
				var replay = register(0, originalKey, png).andExpect(status().isCreated()).andReturn().getResponse();
				assertThat(replay.getContentAsString()).isEqualTo(original.getContentAsString());
				verify(processingPermits, times(2)).tryAcquire();
				verifyNoInteractions(storage);
				assertThat(countImages()).isEqualTo(1);
				assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM receipt", Long.class)).isEqualTo(1);
				try (var files = Files.list(STORAGE)) {
					assertThat(files.toList()).containsExactly(path(storageKey(1)));
				}
			} finally {
				continueProcessing.countDown();
			}
			replacement.get(15, TimeUnit.SECONDS).andExpect(status().isOk());
		}

		assertThat(permits.availablePermits()).isEqualTo(1);
		mvc.perform(upload(otherUrl, 0, UUID.randomUUID(), png).with(asActor(other)).with(csrf().asHeader()))
				.andExpect(status().isCreated());
		assertThat(permits.availablePermits()).isEqualTo(1);
	}

	@Test
	void validationFailureReturnsPermitAndNextImageSucceeds() throws Exception {
		var permits = new Semaphore(1);
		useProcessingPermits(permits);
		register(0, UUID.randomUUID(), new byte[] {(byte) 0xff, (byte) 0xd8, 0})
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_RECEIPT_IMAGE"));
		assertThat(permits.availablePermits()).isEqualTo(1);
		verifyNoInteractions(storage);
		assertThat(countImages()).isZero();
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		assertThat(permits.availablePermits()).isEqualTo(1);
	}

	@Test
	void storesActualPngAndJpegAndKeepsOnlyLatestVisible() throws Exception {
		byte[] png = image("png");
		register(0, UUID.randomUUID(), png).andExpect(status().isCreated())
				.andExpect(header().string("Location", url()))
				.andExpect(header().string(ActorBinding.ACTUAL_ACTOR, Long.toString(host)))
				.andExpect(jsonPath("$.revision").value(1));
		mvc.perform(get(url() + "/image").param("revision", "1").with(asActor(host)))
				.andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/png"))
				.andExpect(header().string(ActorBinding.ACTUAL_ACTOR, Long.toString(host)))
				.andExpect(header().stringValues("Cache-Control", "private, no-store"))
				.andExpect(header().string("X-Content-Type-Options", "nosniff"));

		register(1, UUID.randomUUID(), image("jpeg")).andExpect(status().isOk())
				.andExpect(jsonPath("$.revision").value(2));
		mvc.perform(get(url() + "/image").param("revision", "1").with(asActor(host)))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("RECEIPT_REVISION_CONFLICT"));
		byte[] response = mvc.perform(get(url() + "/image").param("revision", "2").with(asActor(host)))
				.andExpect(status().isOk()).andExpect(header().string("Content-Type", "image/jpeg"))
				.andReturn().getResponse().getContentAsByteArray();
		assertThat(ImageIO.read(new java.io.ByteArrayInputStream(response)).getWidth()).isEqualTo(160);
		assertThat(currentImages()).isEqualTo(1);
	}

	@Test
	void requiresOwnerAndCsrfAndRejectsAmbiguousParts() throws Exception {
		byte[] content = image("png");
		mvc.perform(upload(0, UUID.randomUUID(), content).with(asActor(host)))
				.andExpect(status().isForbidden());
		mvc.perform(upload(0, UUID.randomUUID(), content).with(asActor(other)).with(csrf().asHeader()))
				.andExpect(status().isForbidden());
		mvc.perform(get(url()).with(asActor(other))).andExpect(status().isForbidden());
		mvc.perform(get(url())).andExpect(status().isUnauthorized());
		mvc.perform(upload(0, UUID.randomUUID(), content).file(
				new MockMultipartFile("image", "duplicate", "image/png", content)).with(asActor(host)).with(csrf().asHeader()))
				.andExpect(status().isBadRequest());
		mvc.perform(upload(0, UUID.randomUUID(), content).param("unexpected", "1")
				.with(asActor(host)).with(csrf().asHeader())).andExpect(status().isBadRequest());
	}

	@Test
	void rejectsMissingAndStaleActorBeforeReceiptAccess() throws Exception {
		byte[] content = image("png");
		mvc.perform(upload(0, UUID.randomUUID(), content).with(authenticatedMember(host)).with(csrf().asHeader()))
				.andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_EXPECTED_ACTOR"));
		mvc.perform(upload(0, UUID.randomUUID(), content).with(authenticatedMember(host))
				.with(expectActor(Long.toString(other))).with(csrf().asHeader()))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_CHANGED"))
				.andExpect(header().doesNotExist(ActorBinding.ACTUAL_ACTOR));
		assertThat(countImages()).isZero();

		register(0, UUID.randomUUID(), content).andExpect(status().isCreated());
		mvc.perform(get(url()).with(asActor(host))).andExpect(status().isOk())
				.andExpect(header().string(ActorBinding.ACTUAL_ACTOR, Long.toString(host)));
		mvc.perform(get(url() + "/image").param("revision", "1")
				.with(authenticatedMember(other)).with(expectActor(Long.toString(host))))
				.andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ACCOUNT_CHANGED"));
		mvc.perform(get(url() + "/image").param("revision", "1").with(asActor(other)))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
	}

	@Test
	void retriesOriginalRequestEvenAfterReplacementAndRejectsChangedPayload() throws Exception {
		UUID key = UUID.randomUUID();
		byte[] content = image("png");
		register(0, key, content).andExpect(status().isCreated());
		register(1, UUID.randomUUID(), image("jpeg")).andExpect(status().isOk());
		register(0, key, content).andExpect(status().isCreated()).andExpect(jsonPath("$.revision").value(1));
		register(0, key, image("jpeg")).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_IDEMPOTENCY_CONFLICT"));
		assertThat(countImages()).isEqualTo(2);
	}

	@Test
	void committedReplaySkipsDecodingAndStorageDuringWriteOutage() throws Exception {
		byte[] png = image("png");
		UUID key = UUID.randomUUID();
		var original = register(0, key, png).andExpect(status().isCreated()).andReturn().getResponse();
		StorageKey stored = storageKey(1);
		MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
		byte[] imageHash = sha256.digest(png);
		byte[] expectedHash = sha256.digest(ByteBuffer.allocate(Long.BYTES + imageHash.length)
				.putLong(0).put(imageHash).array());
		assertThat(jdbc.queryForObject("SELECT upload_request_hash FROM receipt_image", byte[].class))
				.isEqualTo(expectedHash);
		clearInvocations(storage, validator);
		doThrow(new IOException("test: storage writes unavailable")).when(storage).put(any(), any(), anyLong());

		var replay = register(0, key, png).andExpect(status().isCreated()).andReturn().getResponse();
		assertThat(replay.getContentAsString()).isEqualTo(original.getContentAsString());
		assertThat(replay.getHeader("Location")).isEqualTo(original.getHeader("Location"));
		register(0, key, new byte[] {1, 2, 3}).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_IDEMPOTENCY_CONFLICT"));
		register(1, key, png).andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECEIPT_IDEMPOTENCY_CONFLICT"));
		mvc.perform(upload(0, key, png).with(asActor(other)).with(csrf().asHeader()))
				.andExpect(status().isForbidden());
		verify(validator, never()).validate(any(byte[].class));
		verifyNoInteractions(storage);
		assertThat(countImages()).isEqualTo(1);
		try (var files = Files.list(STORAGE)) {
			assertThat(files.toList()).containsExactly(path(stored));
		}
	}

	@Test
	void simultaneousFirstCopiesRetainOneRevisionAndFile() throws Exception {
		byte[] png = image("png");
		UUID key = UUID.randomUUID();
		var bothPublished = new java.util.concurrent.CyclicBarrier(2);
		org.mockito.Mockito.doAnswer(invocation -> {
			invocation.callRealMethod();
			bothPublished.await(10, TimeUnit.SECONDS);
			return null;
		}).when(storage).put(any(), any(), anyLong());
		try (var executor = Executors.newFixedThreadPool(2)) {
			var first = executor.submit(() -> register(0, key, png).andExpect(status().isCreated()).andReturn().getResponse());
			var second = executor.submit(() -> register(0, key, png).andExpect(status().isCreated()).andReturn().getResponse());
			assertThat(first.get(15, TimeUnit.SECONDS).getContentAsString())
					.isEqualTo(second.get(15, TimeUnit.SECONDS).getContentAsString());
		}
		assertThat(countImages()).isEqualTo(1);
		try (var files = Files.list(STORAGE)) {
			assertThat(files.toList()).containsExactly(path(storageKey(1)));
		}
	}

	@Test
	void truncatedPngZlibTrailerDoesNotPublishAnImageOrCreateRows() throws Exception {
		byte[] png = image("png");
		int idat = 33; // signature and IHDR
		int length = ByteBuffer.wrap(png).getInt(idat);
		int shortened = length - 4;
		assertThat(ByteBuffer.wrap(png).getInt(idat + 4)).isEqualTo(0x49444154);
		var crc = new CRC32();
		crc.update(png, idat + 4, 4 + shortened);
		int afterIdat = idat + 12 + length;
		byte[] truncated = ByteBuffer.allocate(png.length - 4).put(png, 0, idat).putInt(shortened)
				.put(png, idat + 4, 4 + shortened).putInt((int) crc.getValue())
				.put(png, afterIdat, png.length - afterIdat).array();

		register(0, UUID.randomUUID(), truncated).andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("INVALID_RECEIPT_IMAGE"));
		verifyNoInteractions(storage);
		assertThat(countImages()).isZero();
		assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM receipt", Long.class)).isZero();
		try (var files = Files.list(STORAGE)) {
			assertThat(files.toList()).isEmpty();
		}
	}

	@Test
	void mysqlChecksExactMimeBytesOnDirectInsertAndUpdate() throws Exception {
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		String insert = """
				INSERT INTO receipt_image (receipt_id, revision, is_current, storage_key, content_type, byte_size,
				  width, height, uploaded_at, file_expires_at, detail_expires_at, next_delete_at)
				SELECT receipt_id, 2, 0, UUID_TO_BIN(UUID()), ?, byte_size, width, height, uploaded_at,
				  file_expires_at, detail_expires_at, next_delete_at FROM receipt_image WHERE revision = 1
				""";
		String update = "UPDATE receipt_image SET content_type = ? WHERE revision = 1";
		for (String invalid : List.of("image/png ", " image/png", "IMAGE/PNG", "image/JPEG", "image/gif")) {
			assertThatThrownBy(() -> jdbc.update(insert, invalid)).hasMessageContaining("ck_receipt_image_type");
			assertThatThrownBy(() -> jdbc.update(update, invalid)).hasMessageContaining("ck_receipt_image_type");
		}
		assertThat(jdbc.update(insert, "image/jpeg")).isEqualTo(1);
		assertThat(jdbc.update(update, "image/jpeg")).isEqualTo(1);
		assertThat(jdbc.update(update, "image/png")).isEqualTo(1);
		assertThat(jdbc.update("UPDATE receipt_image SET revision = 3 WHERE revision = 2")).isEqualTo(1);
		assertThat(jdbc.update(insert, "image/png")).isEqualTo(1);
	}

	@Test
	void concurrentReplacementAtSameRevisionHasOneWinner() throws Exception {
		byte[] content = image("png");
		register(0, UUID.randomUUID(), content).andExpect(status().isCreated());
		try (var executor = Executors.newFixedThreadPool(2)) {
			var start = new java.util.concurrent.CyclicBarrier(2);
			java.util.concurrent.Callable<Integer> replace = () -> {
				start.await(10, TimeUnit.SECONDS);
				return register(1, UUID.randomUUID(), content).andReturn().getResponse().getStatus();
			};
			var first = executor.submit(replace);
			var second = executor.submit(replace);
			assertThat(java.util.List.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)))
					.containsExactlyInAnyOrder(200, 409);
		}
		assertThat(currentImages()).isEqualTo(1);
		assertThat(countImages()).isEqualTo(2);
	}

	@Test
	void duplicateCurrentImageIsRejectedByMysql() throws Exception {
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update("""
				INSERT INTO receipt_image (receipt_id, revision, is_current, storage_key, content_type, byte_size,
				  width, height, uploaded_at, file_expires_at, detail_expires_at, next_delete_at)
				SELECT receipt_id, 2, 1, UUID_TO_BIN(UUID()), content_type, byte_size, width, height, uploaded_at,
				  file_expires_at, detail_expires_at, next_delete_at FROM receipt_image WHERE revision = 1
				""")).isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
				.hasMessageContaining("uk_receipt_image_current");
	}

	@Test
	void databaseWriteFailureCompensatesPublishedFile() throws Exception {
		jdbc.execute("ALTER TABLE receipt ADD CONSTRAINT ck_test_receipt_write CHECK (last_revision = 0)");
		try {
			register(0, UUID.randomUUID(), image("png")).andExpect(status().isInternalServerError());
		} finally {
			jdbc.execute("ALTER TABLE receipt DROP CHECK ck_test_receipt_write");
		}
		assertThat(countImages()).isZero();
		try (var files = Files.list(STORAGE)) {
			assertThat(files.toList()).isEmpty();
		}
	}

	@Test
	void expiredImageReturnsGoneAndMetadataRemainsVisible() throws Exception {
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		CLOCK.set(NOW.plus(Duration.ofDays(30)));
		mvc.perform(get(url() + "/image").param("revision", "1").with(asActor(host)))
				.andExpect(status().isGone()).andExpect(jsonPath("$.code").value("RECEIPT_IMAGE_EXPIRED"));
		mvc.perform(get(url()).with(asActor(host))).andExpect(status().isOk())
				.andExpect(jsonPath("$.image.availability").value("EXPIRED"))
				.andExpect(jsonPath("$.lastRevision").value(1));
		cleanup.run();
		assertThat(jdbc.queryForObject("""
				SELECT storage_key IS NULL AND file_deleted_at IS NOT NULL
					AND upload_request_hash IS NULL FROM receipt_image WHERE revision = 1
				""", Boolean.class)).isTrue();
	}

	@Test
	void committedFileSurvivesLostCommitAcknowledgement() throws Exception {
		ReceiptImageTransactions failing = mock(ReceiptImageTransactions.class);
		when(failing.register(eq(host), eq(recruitment), eq(0L), any(), any(), any(), any(), anyInt(), anyInt(), anyInt()))
				.thenAnswer(invocation -> {
					transactions.register(invocation.getArgument(0), invocation.getArgument(1), invocation.getArgument(2),
							invocation.getArgument(3), invocation.getArgument(4), invocation.getArgument(5),
							invocation.getArgument(6), invocation.getArgument(7), invocation.getArgument(8),
							invocation.getArgument(9));
					throw new IllegalStateException("test: response lost after commit");
				});
		when(failing.canDeleteAfterRegistrationFailure(eq(recruitment), any()))
				.thenAnswer(invocation -> transactions.canDeleteAfterRegistrationFailure(recruitment, invocation.getArgument(1)));
		var service = new ReceiptImageService(failing, storage, validator);
		UUID key = UUID.randomUUID();
		byte[] content = image("png");
		assertThatThrownBy(() -> service.upload(host, recruitment, 0, key,
				new MockMultipartFile("image", content))).isInstanceOf(IllegalStateException.class)
				.hasMessage("test: response lost after commit");
		assertThat(countImages()).isEqualTo(1);
		assertThat(Files.exists(path(storageKey(1)))).isTrue();
		register(0, key, content).andExpect(status().isCreated()).andExpect(jsonPath("$.revision").value(1));
		mvc.perform(get(url() + "/image?revision=1").with(asActor(host))).andExpect(status().isOk());
	}

	@Test
	void failedFileDeletionKeepsReferenceAndRetriesAfterDelay() throws Exception {
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		StorageKey previous = storageKey(1);
		register(1, UUID.randomUUID(), image("jpeg")).andExpect(status().isOk());
		doThrow(new IOException("test: delete failed")).doCallRealMethod().when(storage).delete(previous);
		CLOCK.advance(Duration.ofMinutes(5));
		cleanup.run();
		assertThat(Files.exists(path(previous))).isTrue();
		assertThat(jdbc.queryForObject("SELECT delete_attempts FROM receipt_image WHERE revision = 1", Long.class))
				.isEqualTo(1);
		cleanup.run();
		assertThat(Files.exists(path(previous))).isTrue();
		CLOCK.advance(Duration.ofMinutes(5));
		cleanup.run();
		assertThat(Files.exists(path(previous))).isFalse();
		assertThat(jdbc.queryForObject("""
				SELECT storage_key IS NULL AND file_deleted_at IS NOT NULL AND next_delete_at IS NULL
				FROM receipt_image WHERE revision = 1
				""", Boolean.class)).isTrue();
		assertThat(currentImages()).isEqualTo(1);
	}

	@Test
	void orphanSweepOnlyDeletesUnreferencedFilesAfterGrace() throws Exception {
		register(0, UUID.randomUUID(), image("png")).andExpect(status().isCreated());
		StorageKey referenced = storageKey(1);
		StorageKey orphan = new StorageKey(UUID.randomUUID());
		StorageKey recent = new StorageKey(UUID.randomUUID());
		storage.put(orphan, new ByteArrayInputStream(new byte[] {1}), 1);
		storage.put(recent, new ByteArrayInputStream(new byte[] {1}), 1);
		FileTime old = FileTime.from(NOW.minus(Duration.ofDays(2)));
		Files.setLastModifiedTime(path(referenced), old);
		Files.setLastModifiedTime(path(orphan), old);
		Files.setLastModifiedTime(path(recent), FileTime.from(NOW.minus(Duration.ofHours(1))));
		cleanup.run();
		assertThat(Files.exists(path(orphan))).isFalse();
		assertThat(Files.exists(path(referenced))).isTrue();
		assertThat(Files.exists(path(recent))).isTrue();
	}

	@Test
	void applicationRestartServesSameFileFromSameDatabaseAndDirectory() throws Exception {
		UUID key = UUID.randomUUID();
		byte[] stored;
		try (var first = restartedContext()) {
			int port = first.getWebServer().getPort();
			var client = HttpClient.newBuilder().cookieHandler(new CookieManager()).build();
			String password = "test-receipt-password";
			String encoded = first.getBean(PasswordEncoder.class).encode(password);
			jdbc.update("""
					INSERT INTO local_credential (member_id, password_hash, created_at, updated_at)
					VALUES (?, ?, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6))
					""", host, encoded);
			String loginCsrf = csrfToken(client, port);
			var login = request(port, "/api/auth/login").header("Content-Type", "application/x-www-form-urlencoded")
					.header("X-CSRF-TOKEN", loginCsrf)
					.POST(BodyPublishers.ofString("email=receipt-host%40example.com&password=" + password));
			assertThat(client.send(login.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
			String csrf = csrfToken(client, port);
			var oversized = liveUpload(client, port, csrf, UUID.randomUUID(), new byte[5_242_881], 0);
			assertThat(oversized.statusCode()).isEqualTo(413);
			assertThat(JsonPath.<String>read(oversized.body(), "$.code")).isEqualTo("RECEIPT_IMAGE_TOO_LARGE");
			// 각 파일은 5 MiB 이하이지만 multipart 요청 전체는 6 MiB를 넘는다.
			var oversizedRequest = liveUpload(client, port, csrf, UUID.randomUUID(), new byte[3_145_728], 0,
					new byte[3_145_728]);
			assertThat(oversizedRequest.statusCode()).isEqualTo(413);
			assertThat(JsonPath.<String>read(oversizedRequest.body(), "$.code")).isEqualTo("RECEIPT_IMAGE_TOO_LARGE");
			assertThat(liveUpload(client, port, csrf, key, image("jpeg"), 0).statusCode()).isEqualTo(201);
			var read = client.send(request(port, url() + "/image?revision=1")
					.header(ActorBinding.EXPECTED_ACTOR, Long.toString(host)).GET().build(),
					HttpResponse.BodyHandlers.ofByteArray());
			assertThat(read.statusCode()).isEqualTo(200);
			stored = read.body();
		}
		try (var restarted = restartedContext()) {
			MockMvc live = MockMvcBuilders.webAppContextSetup(restarted).apply(springSecurity()).build();
			byte[] afterRestart = live.perform(get(url() + "/image?revision=1").with(asActor(host)))
					.andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
			assertThat(afterRestart).isEqualTo(stored);
		}
	}

	private ServletWebServerApplicationContext restartedContext() {
		return (ServletWebServerApplicationContext) new SpringApplicationBuilder(
				BackendApplication.class).web(WebApplicationType.SERVLET).run("--server.address=127.0.0.1",
						"--server.port=0", "--spring.datasource.url=" + mysql.getJdbcUrl(),
						"--spring.datasource.username=" + mysql.getUsername(),
						"--spring.datasource.password=" + mysql.getPassword(),
						"--miri.receipt.storage-root=" + STORAGE, "--miri.receipt.cleanup-enabled=false");
	}

	private HttpResponse<String> liveUpload(HttpClient client, int port, String csrf, UUID key, byte[] file,
			long expectedRevision, byte[]... extraFiles) throws IOException, InterruptedException {
		String boundary = "miri-receipt-test-" + key;
		String head = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"expectedRevision\"\r\n\r\n"
				+ expectedRevision + "\r\n--" + boundary
				+ "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"test.jpg\"\r\n"
				+ "Content-Type: image/jpeg\r\n\r\n";
		var parts = new java.util.ArrayList<HttpRequest.BodyPublisher>();
		parts.add(BodyPublishers.ofString(head, StandardCharsets.US_ASCII));
		parts.add(BodyPublishers.ofByteArray(file));
		for (byte[] extra : extraFiles) {
			parts.add(BodyPublishers.ofString("\r\n--" + boundary
					+ "\r\nContent-Disposition: form-data; name=\"image\"; filename=\"extra.jpg\"\r\n\r\n"));
			parts.add(BodyPublishers.ofByteArray(extra));
		}
		parts.add(BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
		var body = BodyPublishers.concat(parts.toArray(HttpRequest.BodyPublisher[]::new));
		var request = request(port, url()).header("Content-Type", "multipart/form-data; boundary=" + boundary)
				.header("X-CSRF-TOKEN", csrf).header("Idempotency-Key", key.toString())
				.header(ActorBinding.EXPECTED_ACTOR, Long.toString(host)).PUT(body).build();
		return client.send(request, HttpResponse.BodyHandlers.ofString());
	}

	private static String csrfToken(HttpClient client, int port) throws IOException, InterruptedException {
		var response = client.send(request(port, "/api/auth/csrf").GET().build(), HttpResponse.BodyHandlers.ofString());
		assertThat(response.statusCode()).isEqualTo(200);
		return JsonPath.read(response.body(), "$.token");
	}

	private static HttpRequest.Builder request(int port, String path) {
		return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path));
	}

	private StorageKey storageKey(long revision) {
		return new StorageKey(UUID.fromString(jdbc.queryForObject(
				"SELECT BIN_TO_UUID(storage_key) FROM receipt_image WHERE revision = ?", String.class, revision)));
	}

	private static Path path(StorageKey key) {
		return STORAGE.resolve(key.value() + ".img");
	}

	private ResultActions register(long revision, UUID key, byte[] bytes) throws Exception {
		return mvc.perform(upload(revision, key, bytes).with(asActor(host)).with(csrf().asHeader()));
	}

	private MockMultipartHttpServletRequestBuilder upload(long revision, UUID key, byte[] bytes) {
		return upload(url(), revision, key, bytes);
	}

	private MockMultipartHttpServletRequestBuilder upload(String path, long revision, UUID key, byte[] bytes) {
		var request = multipart(HttpMethod.PUT, path).file(
				new MockMultipartFile("image", "original.txt", "text/plain", bytes));
		request.param("expectedRevision", Long.toString(revision)).header("Idempotency-Key", key);
		return request;
	}

	private long countImages() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM receipt_image", Long.class);
	}

	private long currentImages() {
		return jdbc.queryForObject("SELECT COUNT(*) FROM receipt_image WHERE is_current = 1", Long.class);
	}

	private String url() {
		return "/api/recruitments/" + recruitment + "/receipt";
	}

	static byte[] image(String format) throws IOException {
		var bytes = new ByteArrayOutputStream();
		assertThat(ImageIO.write(new BufferedImage(160, 80, BufferedImage.TYPE_INT_RGB), format, bytes)).isTrue();
		return bytes.toByteArray();
	}

	private static Path tempDirectory() {
		try {
			return Files.createTempDirectory("miri-receipt-api-");
		} catch (IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

}
