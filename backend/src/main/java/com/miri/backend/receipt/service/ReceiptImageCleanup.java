package com.miri.backend.receipt.service;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.CannotCreateTransactionException;

import com.miri.backend.receipt.ReceiptImageProperties;
import com.miri.backend.receipt.repository.ReceiptImageRepository.CleanupTarget;
import com.miri.backend.receipt.storage.LocalReceiptImageStorage;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReceiptImageCleanup {

	private final ReceiptImageTransactions transactions;

	private final LocalReceiptImageStorage storage;

	private final ReceiptImageService uploadService;

	private final ReceiptImageProperties properties;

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
			cleanDueFiles();
		} catch (CannotCreateTransactionException failure) {
			// 종료와 겹친 정리는 다음 기동 때 이어서 처리한다.
			if (!stopping) {
				throw failure;
			}
		}
	}

	private void cleanDueFiles() {
		Instant now = now();
		for (CleanupTarget target : transactions.filesDue(now)) {
			remove(target, now);
		}
		for (CleanupTarget target : transactions.uploadRequestsDue(now)) {
			transactions.purgeUploadRequest(target, now);
		}
		try {
			storage.cleanOrphans(now.minus(properties.orphanGrace()), uploadService::canCollect);
		} catch (IOException failure) {
			log.warn("영수증 파일 잔여물 정리를 완료하지 못했다. 다음 주기에 다시 시도한다.");
		}
	}

	private void remove(CleanupTarget target, Instant now) {
		StorageKey key = transactions.keyToDelete(target, now);
		if (key == null) {
			return;
		}
		boolean deleted = false;
		try {
			storage.delete(key);
			deleted = true;
		} catch (IOException failure) {
			log.warn("영수증 파일 삭제를 다시 예약한다.");
		}
		transactions.finishDeletion(target, key, deleted, now());
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

}
