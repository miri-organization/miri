package com.miri.backend.receipt.domain;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ReceiptExtractionV1;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 영수증 분석 시도(계약서 §1 {@code receipt_analysis}). 작업 상태의 원본이다.
 *
 * <p>상태 관계는 {@code PENDING → RUNNING → SUCCEEDED/FAILED}이고, 교체·확정·취소·이미지 만료는
 * {@code PENDING/RUNNING → INVALIDATED}를 허용한다(계약서 §5). 대기 만료는 {@code PENDING}에서 바로 {@code FAILED}가 될 수
 * 있다. 상태 전이는 이 클래스의 메서드로만 하고, 어느 시점에 호출할지(접수, 선점, 만료, 교체 연계)는 Task 8-6의 Worker와
 * 스케줄러가 정한다. 전송 상태({@code dispatch_state})와 호출 회계도 8-6에서 다룬다. 이 클래스는 V14의 CHECK 조건을
 * 깨는 전이를 만들지 않는다.
 */
@Entity
@Table(name = "receipt_analysis")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReceiptAnalysis {

	public static final int MAX_VERSION_LABEL_LENGTH = 32;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "receipt_id", nullable = false, updatable = false)
	private long receiptId;

	@Column(name = "receipt_revision", nullable = false, updatable = false, columnDefinition = "INT UNSIGNED")
	private long receiptRevision;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "request_key", nullable = false, updatable = false, length = 16)
	private UUID requestKey;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(nullable = false, length = 12)
	private Status status;

	@Column(name = "active_receipt_id", insertable = false, updatable = false)
	private Long activeReceiptId;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "analyzer_mode", nullable = false, updatable = false, length = 8)
	private AnalyzerMode analyzerMode;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "dispatch_state", nullable = false, length = 12)
	private DispatchState dispatchState;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "claim_token", length = 16)
	private UUID claimToken;

	@Column(name = "requested_at", nullable = false, updatable = false)
	private Instant requestedAt;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "lease_until")
	private Instant leaseUntil;

	@Column(name = "dispatch_started_at")
	private Instant dispatchStartedAt;

	@Column(name = "finished_at")
	private Instant finishedAt;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "failure_code", length = 40)
	private AnalysisFailureCode failureCode;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(name = "invalidation_code", length = 24)
	private InvalidationCode invalidationCode;

	@Column(name = "schema_version", nullable = false, updatable = false, columnDefinition = "SMALLINT UNSIGNED")
	private int schemaVersion;

	@Column(name = "prompt_version", nullable = false, updatable = false, length = 32)
	private String promptVersion;

	@Column(name = "matcher_version", nullable = false, updatable = false, length = 32)
	private String matcherVersion;

	@Enumerated(EnumType.STRING)
	@JdbcTypeCode(SqlTypes.VARCHAR)
	@Column(length = 12)
	private ReceiptExtractionV1.Coverage coverage;

	@Column(name = "comparison_version", columnDefinition = "INT UNSIGNED")
	private Long comparisonVersion;

	@Column(name = "edit_version", columnDefinition = "INT UNSIGNED")
	private Long editVersion;

	@Column(name = "used_at")
	private Instant usedAt;

	@Column(name = "detail_purged_at")
	private Instant detailPurgedAt;

	private ReceiptAnalysis(long receiptId, long receiptRevision, UUID requestKey, AnalyzerMode analyzerMode,
			int schemaVersion, String promptVersion, String matcherVersion, Instant requestedAt) {
		Objects.requireNonNull(requestKey, "requestKey");
		Objects.requireNonNull(analyzerMode, "analyzerMode");
		Objects.requireNonNull(requestedAt, "requestedAt");
		if (receiptRevision < 1 || receiptRevision > Receipt.MAX_REVISION || schemaVersion < 1
				|| !validLabel(promptVersion) || !validLabel(matcherVersion)) {
			throw new IllegalArgumentException("Invalid analysis revision or version labels");
		}
		this.receiptId = receiptId;
		this.receiptRevision = receiptRevision;
		this.requestKey = requestKey;
		this.status = Status.PENDING;
		this.analyzerMode = analyzerMode;
		this.dispatchState = DispatchState.NOT_SENT;
		this.requestedAt = requestedAt;
		this.schemaVersion = schemaVersion;
		this.promptVersion = promptVersion;
		this.matcherVersion = matcherVersion;
	}

	/** 접수한 분석 시도. 모집 잠금 아래 담당자·상태·리비전·멱등 키·한도를 검사한 뒤 만든다(검사는 Task 8-6). */
	public static ReceiptAnalysis pending(long receiptId, long receiptRevision, UUID requestKey,
			AnalyzerMode analyzerMode, int schemaVersion, String promptVersion, String matcherVersion,
			Instant requestedAt) {
		return new ReceiptAnalysis(receiptId, receiptRevision, requestKey, analyzerMode, schemaVersion, promptVersion,
				matcherVersion, requestedAt);
	}

	/** 실행을 시작한다. 선점 토큰은 늦게 도착한 결과를 원래 실행과 구분한다. */
	public void claim(UUID token, Instant now, Instant leaseUntil) {
		Objects.requireNonNull(token, "token");
		requireStatus(Status.PENDING);
		if (!leaseUntil.isAfter(now)) {
			throw new IllegalArgumentException("Lease must end after the start");
		}
		this.status = Status.RUNNING;
		this.claimToken = token;
		this.startedAt = now;
		this.leaseUntil = leaseUntil;
	}

	/** 같은 선점 토큰으로 실행 중이고 실행 만료 전인지. 결과 반영의 전제 조건이다. */
	public boolean isRunningWith(UUID token, Instant now) {
		return status == Status.RUNNING && claimToken.equals(token) && now.isBefore(leaseUntil);
	}

	public boolean isActive() {
		return status == Status.PENDING || status == Status.RUNNING;
	}

	/** 상세가 남은 성공 시도인지. 최신 유효 성공본의 후보다. */
	public boolean hasDetail() {
		return status == Status.SUCCEEDED && detailPurgedAt == null;
	}

	/** 추출·비교 결과를 함께 저장하는 트랜잭션에서 호출한다. 최초 비교·편집 버전은 0이다. */
	public void succeed(ReceiptExtractionV1.Coverage coverage, Instant now) {
		requireStatus(Status.RUNNING);
		if (coverage != ReceiptExtractionV1.Coverage.COMPLETE && coverage != ReceiptExtractionV1.Coverage.PARTIAL) {
			throw new IllegalArgumentException("Only readable coverage has a comparison");
		}
		this.status = Status.SUCCEEDED;
		this.coverage = coverage;
		this.comparisonVersion = 0L;
		this.editVersion = 0L;
		this.finishedAt = now;
	}

	/** 담당자 수정·재비교를 반영했다. 비교 버전과 편집 버전을 함께 올린다(계약서 §4). */
	public void recompared() {
		requireDetail();
		this.comparisonVersion = comparisonVersion + 1;
		this.editVersion = editVersion + 1;
	}

	/** 검토만 바뀌었다. 편집 버전만 올린다(계약서 §4). */
	public void reviewed() {
		requireDetail();
		this.editVersion = editVersion + 1;
	}

	public boolean hasVersions(long comparison, long edit) {
		return hasDetail() && comparisonVersion == comparison && editVersion == edit;
	}

	/** AI 활용 구매 확정 트랜잭션에서 한 번 기록한다(계약서 §1). */
	public void markUsed(Instant now) {
		requireDetail();
		if (usedAt != null) {
			throw new IllegalStateException("Analysis was already used");
		}
		this.usedAt = now;
	}

	private void requireDetail() {
		if (!hasDetail()) {
			throw new IllegalStateException("Analysis has no editable detail");
		}
	}

	public void fail(AnalysisFailureCode code, Instant now) {
		Objects.requireNonNull(code, "code");
		requireActive();
		this.status = Status.FAILED;
		this.failureCode = code;
		this.finishedAt = now;
	}

	public void invalidate(InvalidationCode code, Instant now) {
		Objects.requireNonNull(code, "code");
		requireActive();
		this.status = Status.INVALIDATED;
		this.invalidationCode = code;
		this.finishedAt = now;
	}

	/**
	 * 외부 분석기의 전송 직전 예약(계약서 §5 "읽기·전송 예약"). 같은 선점 토큰으로 실행 중일 때만 한 번 {@code DISPATCHING}이
	 * 된다. 이후로는 결과가 무효여도 호출 횟수 회계에 남는다.
	 */
	public void reserveDispatch(Instant now) {
		requireStatus(Status.RUNNING);
		if (analyzerMode != AnalyzerMode.EXTERNAL || dispatchState != DispatchState.NOT_SENT) {
			throw new IllegalStateException("Only an external attempt that was not sent can reserve dispatch");
		}
		this.dispatchState = DispatchState.DISPATCHING;
		this.dispatchStartedAt = now;
	}

	/**
	 * 같은 선점 토큰의 전송 증거를 회계 상태에 기록한다(계약서 §5 "늦은 증거"). 결과 반영 여부나 시도의 종료 상태와 관계없이
	 * 전송 예약 이후에만 반영하며, {@code SENT}는 바꾸지 않는다. 상세 결과나 모집 상태를 되살리지 않는다.
	 *
	 * @return 상태가 바뀌었는지
	 */
	public boolean recordDelivery(UUID token, DeliveryEvidence evidence) {
		Objects.requireNonNull(evidence, "evidence");
		if (analyzerMode != AnalyzerMode.EXTERNAL || claimToken == null || !claimToken.equals(token)
				|| dispatchState == DispatchState.NOT_SENT || dispatchState == DispatchState.SENT) {
			return false;
		}
		DispatchState next = switch (evidence) {
			case SENT -> DispatchState.SENT;
			case UNCERTAIN -> DispatchState.UNCERTAIN;
			case NOT_SENT -> DispatchState.NOT_SENT;
		};
		boolean changed = next != dispatchState;
		this.dispatchState = next;
		return changed;
	}

	/** 접수 후 대기 기한이 지났는지. 지난 작업은 선점하지 않고 {@code WORKER_LOST}로 끝낸다. */
	public boolean isPendingExpired(Instant now, Duration pendingTimeout) {
		return status == Status.PENDING && !now.isBefore(requestedAt.plus(pendingTimeout));
	}

	/** 실행 소유권 기한이 지났는지. 지난 작업의 결과는 반영하지 않는다. */
	public boolean isLeaseExpired(Instant now) {
		return status == Status.RUNNING && !now.isBefore(leaseUntil);
	}

	/**
	 * 대기 기한이나 실행 기한이 지난 작업을 {@code WORKER_LOST}로 끝낸다. 전송 예약 뒤 확인할 방법이 없는 실행은 전송 불명으로
	 * 남긴다. 만료된 실행은 다시 보내지 않는다(계약서 §5).
	 */
	public void loseWorker(Instant now) {
		if (dispatchState == DispatchState.DISPATCHING) {
			this.dispatchState = DispatchState.UNCERTAIN;
		}
		fail(AnalysisFailureCode.WORKER_LOST, now);
	}

	/**
	 * 끝난 시도에 남은 전송 예약의 실행 기한이 지났으면 전송 불명으로 바꾼다. 실행 중 무효화된 외부 시도는 상태가 이미
	 * {@code INVALIDATED}라 {@link #loseWorker}의 대상이 아니므로, 결과를 반영하지 못한 Worker의 예약이 영구히
	 * {@code DISPATCHING}으로 남지 않게 한다. 시도의 종료 상태와 호출 차감은 그대로이고, 늦게 온 전송 증거는
	 * {@link #recordDelivery}로 여전히 반영된다.
	 *
	 * @return 상태가 바뀌었는지
	 */
	public boolean expireDispatch(Instant now) {
		if (isActive() || dispatchState != DispatchState.DISPATCHING || leaseUntil == null || now.isBefore(leaseUntil)) {
			return false;
		}
		this.dispatchState = DispatchState.UNCERTAIN;
		return true;
	}

	/**
	 * 보관 기한이 지난 성공 상세를 지웠다고 표시한다(계약서 §1·§7, NFR-17). 줄·비교 행 삭제와 같은 트랜잭션에서 호출한다.
	 * 커버리지와 두 버전을 비우고, 상태·전송 상태·활용 시각 같은 회계·확정 기록은 남긴다.
	 */
	public void purgeDetail(Instant now) {
		requireDetail();
		this.coverage = null;
		this.comparisonVersion = null;
		this.editVersion = null;
		this.detailPurgedAt = now;
	}

	private void requireStatus(Status expected) {
		if (status != expected) {
			throw new IllegalStateException("Analysis is " + status + ", expected " + expected);
		}
	}

	private void requireActive() {
		if (!isActive()) {
			throw new IllegalStateException("Analysis already finished: " + status);
		}
	}

	private static boolean validLabel(String label) {
		return label != null && !label.isBlank() && label.length() <= MAX_VERSION_LABEL_LENGTH;
	}

	public enum Status {

		PENDING,

		RUNNING,

		SUCCEEDED,

		FAILED,

		INVALIDATED

	}

	public enum AnalyzerMode {

		FAKE,

		EXTERNAL

	}

	public enum DispatchState {

		NOT_SENT,

		DISPATCHING,

		SENT,

		UNCERTAIN

	}

	public enum InvalidationCode {

		REPLACED,

		PURCHASE_ENDED,

		IMAGE_EXPIRED

	}

}
