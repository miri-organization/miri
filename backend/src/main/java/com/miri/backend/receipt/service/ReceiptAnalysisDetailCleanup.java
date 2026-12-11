package com.miri.backend.receipt.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

import com.miri.backend.receipt.repository.ReceiptAnalysisRepository.DetailTarget;
import com.miri.backend.receipt.service.ReceiptAnalysisRetention.Cursor;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * 분석 상세 보관 만료 정리의 주기 실행. 기존 영수증 파일 정리와 같은 주기·스케줄링 설정({@code miri.receipt.cleanup-delay},
 * {@code miri.receipt.cleanup-enabled})을 쓴다. 시도마다 {@link ReceiptAnalysisRetention#purge}의 트랜잭션이 따로 열린다.
 *
 * <p>한 대상의 실패는 그 대상의 트랜잭션만 롤백하고 다음 대상으로 넘어간다. 후보는 {@code (기한, ID)} 커서로 넘기며 읽으므로
 * 실패한 대상이 묶음 크기만큼 앞에 쌓여도 뒤의 대상을 계속 처리한다. 실패한 대상은 상세가 그대로 남아 다음 주기에 처음부터 다시
 * 읽힌다. 한 주기는 묶음 크기만큼 지우거나 후보가 끝나면 멈춘다. DB 연결 자체를 얻지 못하면 주기를 멈춘다. 실패 로그에는 분석
 * ID와 예외 유형만 남기고 예외 메시지·원문·검토 사유는 남기지 않는다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiptAnalysisDetailCleanup {

	private final ReceiptAnalysisRetention retention;

	private final Clock clock;

	private volatile boolean stopping;

	@EventListener(ContextClosedEvent.class)
	void stopOnContextClose() {
		stopping = true;
	}

	@Scheduled(fixedDelayString = "${miri.receipt.cleanup-delay:PT1M}",
			initialDelayString = "${miri.receipt.cleanup-delay:PT1M}")
	public void run() {
		if (stopping) {
			return;
		}
		try {
			purgeDue();
		} catch (CannotCreateTransactionException failure) {
			// 종료와 겹친 정리는 다음 기동 때 이어서 처리한다.
			if (!stopping) {
				throw failure;
			}
		}
	}

	/**
	 * 기한이 지난 상세를 한 묶음 정리한다.
	 *
	 * @return 이번에 지운 시도 수
	 */
	public int purgeDue() {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		int limit = retention.batchSize();
		int purged = 0;
		Cursor cursor = Cursor.START;
		while (purged < limit) {
			List<DetailTarget> page = retention.due(now, cursor);
			if (page.isEmpty()) {
				break;
			}
			for (DetailTarget target : page) {
				cursor = Cursor.after(target);
				if (purge(target, now)) {
					purged++;
					if (purged == limit) {
						break;
					}
				}
			}
		}
		return purged;
	}

	private boolean purge(DetailTarget target, Instant now) {
		try {
			return retention.purge(target.getRecruitmentId(), target.getAnalysisId(), now);
		} catch (CannotCreateTransactionException unavailable) {
			throw unavailable;
		} catch (RuntimeException failure) {
			// 예외 메시지에는 SQL 값이나 원문이 섞일 수 있어 남기지 않는다.
			log.warn("분석 {}의 상세 보관 만료 정리에 실패했다. 다음 주기에 다시 시도한다. 원인 유형: {}",
					target.getAnalysisId(), failure.getClass().getSimpleName());
			return false;
		}
	}

}
