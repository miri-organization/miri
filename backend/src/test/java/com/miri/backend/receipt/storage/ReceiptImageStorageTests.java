package com.miri.backend.receipt.storage;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;

class ReceiptImageStorageTests {

	@TempDir
	Path root;

	@Test
	void publishedImageIsAvailableAfterRecreatingStorage() throws IOException {
		StorageKey key = newKey();
		byte[] content = { 1, 2, 3 };
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		storage.put(key, new ByteArrayInputStream(content), content.length);

		LocalReceiptImageStorage restartedStorage = new LocalReceiptImageStorage(root);
		try (InputStream stored = restartedStorage.open(key)) {
			assertArrayEquals(content, stored.readAllBytes());
		}
	}

	@Test
	void rejectedReplacementPreservesPreviouslyPublishedBytes() throws IOException {
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		StorageKey key = newKey();
		storage.put(key, new ByteArrayInputStream(new byte[] { 1 }), 1);

		assertThrows(FileAlreadyExistsException.class,
				() -> storage.put(key, new ByteArrayInputStream(new byte[] { 2 }), 1));
		try (InputStream stored = storage.open(key)) {
			assertArrayEquals(new byte[] { 1 }, stored.readAllBytes());
		}
	}

	@Test
	void neitherShortNorLongInputPublishesAFile() throws IOException {
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		StorageKey shortKey = newKey();
		StorageKey longKey = newKey();
		byte[] content = { 1, 2 };

		assertThrows(IOException.class, () -> storage.put(shortKey, new ByteArrayInputStream(content), 3));
		assertThrows(IOException.class, () -> storage.put(longKey, new ByteArrayInputStream(content), 1));
		assertThrows(NoSuchFileException.class, () -> storage.open(shortKey));
		assertThrows(NoSuchFileException.class, () -> storage.open(longKey));
		try (var files = Files.list(root)) {
			assertEquals(0, files.count());
		}
	}

	@Test
	void imageRemainsUnavailableUntilAllBytesHaveBeenRead() throws IOException {
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		StorageKey key = newKey();

		InputStream source = new ByteArrayInputStream(new byte[] { 1 }) {
			@Override
			public synchronized int read() {
				assertThrows(NoSuchFileException.class, () -> storage.open(key));
				return super.read();
			}
		};
		storage.put(key, source, 1);

		try (InputStream stored = storage.open(key)) {
			assertEquals(1, stored.read());
		}
	}

	@Test
	void deletionCanBeRepeated() throws IOException {
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		StorageKey key = newKey();
		storage.put(key, new ByteArrayInputStream(new byte[] { 1 }), 1);

		storage.delete(key);
		storage.delete(key);

		assertThrows(NoSuchFileException.class, () -> storage.open(key));
	}

	@Test
	void cleanupRemovesOnlyOldEligiblePublishedAndStagedFiles() throws IOException {
		LocalReceiptImageStorage storage = new LocalReceiptImageStorage(root);
		StorageKey orphan = newKey();
		StorageKey abandoned = newKey();
		StorageKey referenced = newKey();
		StorageKey inFlight = newKey();
		StorageKey fresh = newKey();
		Instant cutoff = Instant.parse("2026-12-01T00:00:00Z");
		Instant old = cutoff.minusSeconds(60);
		writeFile(orphan.value() + ".img", old);
		writeFile(abandoned.value() + ".part", old);
		writeFile(referenced.value() + ".img", old);
		writeFile(inFlight.value() + ".part", old);
		writeFile(fresh.value() + ".img", cutoff.plusSeconds(60));
		writeFile("unrelated.part", old);

		storage.cleanOrphans(cutoff, key -> !Set.of(referenced, inFlight).contains(key));

		assertFalse(Files.exists(root.resolve(orphan.value() + ".img")));
		assertFalse(Files.exists(root.resolve(abandoned.value() + ".part")));
		assertTrue(Files.exists(root.resolve(referenced.value() + ".img")));
		assertTrue(Files.exists(root.resolve(inFlight.value() + ".part")));
		assertTrue(Files.exists(root.resolve(fresh.value() + ".img")));
		assertTrue(Files.exists(root.resolve("unrelated.part")));
	}

	private void writeFile(String name, Instant modifiedAt) throws IOException {
		Path path = root.resolve(name);
		Files.write(path, new byte[] { 1 });
		Files.setLastModifiedTime(path, FileTime.from(modifiedAt));
	}

	private static StorageKey newKey() {
		return new StorageKey(UUID.randomUUID());
	}

}
