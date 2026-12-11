package com.miri.backend.receipt.service;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

import com.miri.backend.receipt.ReceiptAnalysisProperties;
import com.miri.backend.receipt.analysis.AnalysisFailureCode;
import com.miri.backend.receipt.analysis.AnalysisOutcome;
import com.miri.backend.receipt.analysis.DeliveryEvidence;
import com.miri.backend.receipt.analysis.ReceiptImageAnalyzer;
import com.miri.backend.receipt.analysis.ReceiptImageInput;
import com.miri.backend.receipt.repository.ReceiptAnalysisRepository.JobTarget;
import com.miri.backend.receipt.storage.ReceiptImageStorage;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 영수증 분석 Worker(Task 8-6, 계약서 §5). {@code receipt_analysis}가 작업 상태의 원본이고, 이 클래스는 단일 서버의 DB
 * 스케줄러와 고정 크기 전용 실행 스레드만 가진다.
 *
 * <p>주기마다 대기 기한·실행 기한·이미지 기한이 지난 작업을 정리한 뒤, 빈 실행 스레드 수만큼 대기 작업을 실행 스레드에 넘긴다.
 * 실행 스레드는 작업을 시작할 때 선점하고, 저장 파일 읽기와 분석기 호출을 트랜잭션·모집 잠금 밖에서 한 뒤 결과를 반영한다.
 * 실행 대기열은 두지 않는다. 넘기지 못한 작업과 재기동 전에 남은 {@code PENDING}은 DB에서 다시 발견된다. 실행 기한이 지난
 * {@code RUNNING}은 다시 보내지 않고 {@code WORKER_LOST}로 끝낸다.
 *
 * <p>분석기 빈이 없어도 만료·복구 정리({@link #sweep})는 계속하고, 새 실행만 넘기지 않는다. 주기 실행은 기존 영수증 스케줄링 설정({@code miri.receipt.cleanup-enabled})을
 * 따른다. 파일·원문·모델 응답은 로그에 남기지 않는다.
 */
@Slf4j
@Component
public class ReceiptAnalysisWorker {

	private final ReceiptAnalysisJobs jobs;

	private final ReceiptAnalysisTransactions transactions;

	private final ReceiptAnalysisRecorder recorder;

	private final ReceiptImageStorage storage;

	private final ObjectProvider<ReceiptImageAnalyzer> analyzers;

	private final ReceiptAnalysisProperties properties;

	private final Set<Long> inFlight = ConcurrentHashMap.newKeySet();

	private ThreadPoolTaskExecutor executor;

	private volatile boolean stopping;

	public ReceiptAnalysisWorker(ReceiptAnalysisJobs jobs, ReceiptAnalysisTransactions transactions,
			ReceiptAnalysisRecorder recorder, ReceiptImageStorage storage,
			ObjectProvider<ReceiptImageAnalyzer> analyzers, ReceiptAnalysisProperties properties) {
		this.jobs = jobs;
		this.transactions = transactions;
		this.recorder = recorder;
		this.storage = storage;
		this.analyzers = analyzers;
		this.properties = properties;
	}

	/**
	 * Spring Boot의 기본 작업 실행기를 대신하지 않도록 빈으로 등록하지 않고 이 Worker가 직접 소유한다. 대기열 0이라 빈 스레드가
	 * 없으면 넘기기를 거절한다.
	 */
	@PostConstruct
	void start() {
		executor = new ThreadPoolTaskExecutor();
		executor.setCorePoolSize(properties.workerThreads());
		executor.setMaxPoolSize(properties.workerThreads());
		executor.setQueueCapacity(0);
		executor.setThreadNamePrefix("receipt-analysis-");
		executor.setWaitForTasksToCompleteOnShutdown(false);
		executor.initialize();
	}

	@EventListener(ContextClosedEvent.class)
	void stopOnContextClose() {
		stopping = true;
	}

	@PreDestroy
	void shutdown() {
		stopping = true;
		executor.shutdown();
	}

	@Scheduled(fixedDelayString = "${miri.receipt.analysis.poll-delay:1s}",
			initialDelayString = "${miri.receipt.analysis.poll-delay:1s}")
	public void poll() {
		if (stopping) {
			return;
		}
		try {
			// 분석기를 끈 배포에서도 남은 PENDING·RUNNING의 만료와 전송 예약 정리는 해야 한다.
			sweep();
			if (analyzers.getIfAvailable() != null) {
				dispatch();
			}
		} catch (CannotCreateTransactionException failure) {
			// 종료와 겹친 주기는 다음 기동 때 DB에서 이어서 처리한다.
			if (!stopping) {
				throw failure;
			}
		}
	}

	/**
	 * 대기 기한, 실행 기한, 이미지 기한이 지난 작업과 끝난 시도에 남은 전송 예약을 정리한다. 작업마다 모집 잠금을 따로 얻는다.
	 * 분석기 설정과 관계없이 동작한다.
	 */
	public void sweep() {
		int batch = Math.max(properties.maxPending(), properties.workerThreads());
		jobs.pendingExpired(batch).forEach(target -> jobs.expirePending(target.getRecruitmentId(), target.getAnalysisId()));
		jobs.leaseExpired(batch).forEach(target -> jobs.expireLease(target.getRecruitmentId(), target.getAnalysisId()));
		jobs.imageExpired(batch)
				.forEach(target -> jobs.invalidateIfStale(target.getRecruitmentId(), target.getAnalysisId()));
		jobs.dispatchExpired(batch)
				.forEach(target -> jobs.expireDispatch(target.getRecruitmentId(), target.getAnalysisId()));
	}

	/**
	 * 빈 실행 스레드 수만큼 대기 작업을 넘긴다. 이미 넘긴 작업은 건너뛴다. 같은 작업이 두 번 넘어가도 선점은 한 번만 성공한다.
	 *
	 * @return 넘긴 작업 수
	 */
	public int dispatch() {
		int free = properties.workerThreads() - inFlight.size();
		if (free <= 0) {
			return 0;
		}
		List<JobTarget> targets = jobs.claimable(free + inFlight.size());
		int submitted = 0;
		for (JobTarget target : targets) {
			if (submitted == free) {
				break;
			}
			long analysisId = target.getAnalysisId();
			if (!inFlight.add(analysisId)) {
				continue;
			}
			try {
				executor.execute(() -> {
					try {
						process(target.getRecruitmentId(), analysisId);
					} finally {
						inFlight.remove(analysisId);
					}
				});
				submitted++;
			} catch (TaskRejectedException saturated) {
				inFlight.remove(analysisId);
				break;
			}
		}
		return submitted;
	}

	/** 실행 중이거나 넘겨진 작업 수. */
	public int inFlightCount() {
		return inFlight.size();
	}

	/**
	 * 작업 하나를 호출한 스레드에서 끝까지 실행한다. 선점 → 파일 읽기 → (외부 분석기만) 전송 예약 → 분석기 호출 → 결과 반영
	 * 순서이며, 선점·전송 예약·결과 반영만 짧은 잠금 트랜잭션이다.
	 */
	public void process(long recruitmentId, long analysisId) {
		ReceiptImageAnalyzer analyzer = analyzers.getIfAvailable();
		if (analyzer == null) {
			return;
		}
		Optional<ReceiptAnalysisJobs.Claim> claimed = jobs.claim(recruitmentId, analysisId, analyzer.external());
		if (claimed.isEmpty()) {
			return;
		}
		ReceiptAnalysisJobs.Claim claim = claimed.get();
		byte[] image;
		try (InputStream input = storage.open(claim.key())) {
			image = input.readAllBytes();
		} catch (IOException unreadable) {
			record(claim, new AnalysisOutcome.Failure(AnalysisFailureCode.IMAGE_UNAVAILABLE, DeliveryEvidence.NOT_SENT));
			return;
		}
		if (claim.external() && !transactions.reserveDispatch(recruitmentId, analysisId, claim.token())) {
			// 선점 이후 교체·확정·만료가 먼저 일어났다. 보내지 않고 무효화·만료 처리에 맡긴다.
			return;
		}
		AnalysisOutcome outcome;
		try {
			outcome = analyzer.analyze(new ReceiptImageInput(image, claim.contentType(), claim.schemaVersion(),
					claim.promptVersion()));
		} catch (RuntimeException failure) {
			log.warn("영수증 분석기가 예외로 끝났다. 분석 {}를 실패로 기록한다.", analysisId);
			outcome = new AnalysisOutcome.Failure(AnalysisFailureCode.PROVIDER_UNAVAILABLE,
					claim.external() ? DeliveryEvidence.UNCERTAIN : DeliveryEvidence.NOT_SENT);
		}
		record(claim, outcome);
	}

	private void record(ReceiptAnalysisJobs.Claim claim, AnalysisOutcome outcome) {
		try {
			recorder.complete(claim.analysisId(), claim.token(), outcome);
		} catch (RuntimeException failure) {
			// 반영하지 못한 실행은 실행 기한이 지나면 WORKER_LOST로 끝난다. 모델 응답은 남기지 않는다.
			log.warn("영수증 분석 {}의 결과를 반영하지 못했다.", claim.analysisId());
		}
	}

}
