package com.miri.backend.receipt.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1.Coverage;
import com.miri.backend.receipt.domain.ReceiptAnalysis.AnalyzerMode;
import com.miri.backend.receipt.domain.ReceiptAnalysis.InvalidationCode;
import com.miri.backend.receipt.domain.ReceiptAnalysis.Status;

/** 분석 시도의 상태 전이가 V14 CHECK 조건을 깨지 않는지 DB 없이 확인한다. */
class ReceiptAnalysisTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private static final UUID TOKEN = UUID.randomUUID();

	private static ReceiptAnalysis pending() {
		return ReceiptAnalysis.pending(1, 1, UUID.randomUUID(), AnalyzerMode.FAKE, 1, "prompt-v1", "matcher-v1", NOW);
	}

	private static ReceiptAnalysis running() {
		ReceiptAnalysis analysis = pending();
		analysis.claim(TOKEN, NOW, NOW.plusSeconds(60));
		return analysis;
	}

	@Test
	void startsPendingWithoutClaimOrDispatch() {
		ReceiptAnalysis analysis = pending();

		assertThat(analysis.getStatus()).isEqualTo(Status.PENDING);
		assertThat(analysis.getDispatchState()).isEqualTo(ReceiptAnalysis.DispatchState.NOT_SENT);
		assertThat(analysis.getClaimToken()).isNull();
		assertThat(analysis.isActive()).isTrue();
		assertThat(analysis.hasDetail()).isFalse();
	}

	@Test
	void rejectsInvalidRevisionAndVersionLabels() {
		assertThatThrownBy(() -> ReceiptAnalysis.pending(1, 0, UUID.randomUUID(), AnalyzerMode.FAKE, 1, "p", "m", NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ReceiptAnalysis.pending(1, 1, UUID.randomUUID(), AnalyzerMode.FAKE, 0, "p", "m", NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ReceiptAnalysis.pending(1, 1, UUID.randomUUID(), AnalyzerMode.FAKE, 1, " ", "m", NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ReceiptAnalysis.pending(1, 1, UUID.randomUUID(), AnalyzerMode.FAKE, 1, "p",
				"m".repeat(33), NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void ownershipNeedsTheSameTokenBeforeTheLeaseEnds() {
		ReceiptAnalysis analysis = running();

		assertThat(analysis.isRunningWith(TOKEN, NOW.plusSeconds(59))).isTrue();
		assertThat(analysis.isRunningWith(TOKEN, NOW.plusSeconds(60))).isFalse();
		assertThat(analysis.isRunningWith(UUID.randomUUID(), NOW)).isFalse();
		assertThat(pending().isRunningWith(TOKEN, NOW)).isFalse();
		assertThatThrownBy(() -> pending().claim(TOKEN, NOW, NOW)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void successSetsCoverageAndInitialVersions() {
		ReceiptAnalysis analysis = running();
		analysis.succeed(Coverage.PARTIAL, NOW.plusSeconds(5));

		assertThat(analysis.getStatus()).isEqualTo(Status.SUCCEEDED);
		assertThat(analysis.getCoverage()).isEqualTo(Coverage.PARTIAL);
		assertThat(analysis.getComparisonVersion()).isZero();
		assertThat(analysis.getEditVersion()).isZero();
		assertThat(analysis.getFinishedAt()).isEqualTo(NOW.plusSeconds(5));
		assertThat(analysis.hasDetail()).isTrue();
		assertThat(analysis.isRunningWith(TOKEN, NOW)).isFalse();
	}

	@Test
	void rejectsTransitionsOutsideTheStateModel() {
		assertThatThrownBy(() -> pending().succeed(Coverage.COMPLETE, NOW)).isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> running().succeed(Coverage.UNREADABLE, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		ReceiptAnalysis finished = running();
		finished.fail(AnalysisFailureCode.TIMEOUT, NOW);
		assertThatThrownBy(() -> finished.fail(AnalysisFailureCode.TIMEOUT, NOW))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> finished.invalidate(InvalidationCode.REPLACED, NOW))
				.isInstanceOf(IllegalStateException.class);
		assertThatThrownBy(() -> finished.claim(TOKEN, NOW, NOW.plusSeconds(1)))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void pendingOrRunningAttemptsCanFailOrBeInvalidated() {
		ReceiptAnalysis expired = pending();
		expired.fail(AnalysisFailureCode.WORKER_LOST, NOW);
		ReceiptAnalysis replaced = running();
		replaced.invalidate(InvalidationCode.REPLACED, NOW);

		assertThat(expired.getStatus()).isEqualTo(Status.FAILED);
		assertThat(expired.getFailureCode()).isEqualTo(AnalysisFailureCode.WORKER_LOST);
		assertThat(replaced.getStatus()).isEqualTo(Status.INVALIDATED);
		assertThat(replaced.getInvalidationCode()).isEqualTo(InvalidationCode.REPLACED);
		assertThat(replaced.isActive()).isFalse();
		assertThat(replaced.getFinishedAt()).isEqualTo(NOW);
	}

}
