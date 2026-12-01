package com.miri.backend.receipt.service;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.CannotCreateTransactionException;

import com.miri.backend.receipt.ReceiptImageProperties;
import com.miri.backend.receipt.storage.LocalReceiptImageStorage;

class ReceiptImageCleanupTests {

	private static final Instant NOW = Instant.parse("2026-12-01T05:00:00Z");

	private final ReceiptImageTransactions transactions = mock(ReceiptImageTransactions.class);
	private final LocalReceiptImageStorage storage = mock(LocalReceiptImageStorage.class);
	private final ReceiptImageCleanup cleanup = new ReceiptImageCleanup(transactions, storage,
			mock(ReceiptImageService.class), mock(ReceiptImageProperties.class), Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void skipsCleanupAfterContextClose() {
		cleanup.stopOnContextClose();
		cleanup.run();
		verifyNoInteractions(transactions, storage);
	}

	@Test
	void stopsQuietlyIfClosingDatabaseRacesWithAnExistingCleanupCycle() {
		when(transactions.filesDue(NOW)).thenAnswer(invocation -> {
			cleanup.stopOnContextClose();
			throw new CannotCreateTransactionException("test: database closing");
		});
		assertThatCode(cleanup::run).doesNotThrowAnyException();
		verifyNoInteractions(storage);
	}

	@Test
	void surfacesDatabaseFailureWhenNotShuttingDown() {
		when(transactions.filesDue(NOW)).thenThrow(new CannotCreateTransactionException("test: database unavailable"));
		assertThatThrownBy(cleanup::run).isInstanceOf(CannotCreateTransactionException.class);
	}

}
