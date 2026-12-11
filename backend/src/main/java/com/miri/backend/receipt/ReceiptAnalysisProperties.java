package com.miri.backend.receipt;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import com.miri.backend.receipt.domain.ReceiptAnalysis;

/**
 * 분석 Worker 설정(계약서 §5의 8-6 시작값). 유료 운영 전에 PoC로 조정한다.
 *
 * @param workerThreads 전용 실행 스레드 수. 대기열은 두지 않는다(대기 작업은 DB의 {@code PENDING}이 원본이다)
 * @param lease 선점 후 실행 소유권 기한. 지나면 결과를 반영하지 않고 {@code WORKER_LOST}로 끝낸다
 * @param pendingTimeout 접수 후 선점되지 못한 작업의 대기 기한
 * @param maxPending 서비스 전체에서 대기 기한 안의 {@code PENDING} 상한. 접수 시점 조회 기준이다
 * @param promptVersion 접수 때 시도에 고정하는 지시문 버전
 * @param matcherVersion 접수 때 시도에 고정하는 매칭 규칙 버전
 */
@ConfigurationProperties("miri.receipt.analysis")
public record ReceiptAnalysisProperties(@DefaultValue("2") int workerThreads, @DefaultValue("60s") Duration lease,
		@DefaultValue("5m") Duration pendingTimeout, @DefaultValue("50") int maxPending,
		@DefaultValue("receipt-v1") String promptVersion, @DefaultValue("matcher-v1") String matcherVersion) {

	public ReceiptAnalysisProperties {
		if (workerThreads < 1 || maxPending < 1 || !positive(lease) || !positive(pendingTimeout)
				|| !validLabel(promptVersion) || !validLabel(matcherVersion)) {
			throw new IllegalArgumentException("Invalid receipt analysis worker settings");
		}
	}

	private static boolean positive(Duration duration) {
		return duration != null && !duration.isZero() && !duration.isNegative();
	}

	private static boolean validLabel(String label) {
		return label != null && !label.isBlank() && label.length() <= ReceiptAnalysis.MAX_VERSION_LABEL_LENGTH;
	}

}
