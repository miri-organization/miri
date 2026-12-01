package com.miri.backend.receipt.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/** 앱 전용 영속 볼륨의 한 디렉터리 안에서 파일을 게시한다. */
public class LocalReceiptImageStorage implements ReceiptImageStorage {

	private static final String IMAGE_SUFFIX = ".img";

	private static final String STAGING_SUFFIX = ".part";

	private static final Pattern RECEIPT_FILE = Pattern.compile(
			"([0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})\\.(img|part)");

	private final Path root;

	public LocalReceiptImageStorage(Path root) throws IOException {
		Path directory = root.toAbsolutePath().normalize();
		Files.createDirectories(directory, permissions(directory, "rwx------"));
		if (!Files.readAttributes(directory, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isDirectory()) {
			throw new IOException("영수증 저장 루트가 일반 디렉터리가 아닙니다.");
		}
		this.root = directory;
		verifyVolume();
	}

	@Override
	public void put(StorageKey key, InputStream data, long length) throws IOException {
		if (length < 0) {
			throw new IllegalArgumentException("영수증 파일 길이가 음수입니다.");
		}
		Path staging = path(key, STAGING_SUFFIX);
		Path target = path(key, IMAGE_SUFFIX);
		Files.createFile(staging, permissions(staging, "rw-------"));
		boolean published = false;
		try {
			write(staging, data, length);
			// 하드 링크 이름 생성은 원자적이다. 기존 경로가 있으면 파일을 교체하지 않고 실패한다.
			Files.createLink(target, staging);
			published = true;
			Files.delete(staging);
		} catch (IOException | RuntimeException failure) {
			if (published) {
				deleteAfterFailure(target, failure);
			}
			deleteAfterFailure(staging, failure);
			throw failure;
		}
	}

	@Override
	public InputStream open(StorageKey key) throws IOException {
		Path path = path(key, IMAGE_SUFFIX);
		requireRegularFile(path);
		return Files.newInputStream(path, LinkOption.NOFOLLOW_LINKS);
	}

	@Override
	public void delete(StorageKey key) throws IOException {
		Path path = path(key, IMAGE_SUFFIX);
		try {
			requireRegularFile(path);
			Files.deleteIfExists(path);
		} catch (NoSuchFileException ignored) {
			// 이전 삭제가 완료됐어도 같은 작업을 다시 처리할 수 있다.
		}
	}

	/** DB에서 참조하는 키와 등록 진행 중인 키는 호출자가 제외한다. */
	public void cleanOrphans(Instant cutoff, Predicate<StorageKey> canDelete) throws IOException {
		IOException firstFailure = null;
		try (DirectoryStream<Path> files = Files.newDirectoryStream(root)) {
			for (Path path : files) {
				var filename = RECEIPT_FILE.matcher(path.getFileName().toString());
				if (!filename.matches()) {
					continue;
				}
				try {
					var attrs = Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
					if (attrs.isRegularFile() && !attrs.lastModifiedTime().toInstant().isAfter(cutoff)
							&& canDelete.test(new StorageKey(UUID.fromString(filename.group(1))))) {
						Files.deleteIfExists(path);
					}
				} catch (NoSuchFileException ignored) {
					// 다른 정리 작업 또는 업로드가 이미 이 경로를 제거했다.
				} catch (IOException failure) {
					if (firstFailure == null) {
						firstFailure = failure;
					} else {
						firstFailure.addSuppressed(failure);
					}
				}
			}
		}
		if (firstFailure != null) {
			throw firstFailure;
		}
	}

	private void verifyVolume() throws IOException {
		StorageKey probe = new StorageKey(UUID.randomUUID());
		put(probe, new ByteArrayInputStream(new byte[] { 42 }), 1);
		try (InputStream data = open(probe)) {
			if (data.read() != 42) {
				throw new IOException("영수증 저장 볼륨에서 게시한 파일을 읽지 못했습니다.");
			}
		} finally {
			delete(probe);
		}
	}

	private Path path(StorageKey key, String suffix) {
		return root.resolve(key.value() + suffix);
	}

	private static void write(Path staging, InputStream data, long length) throws IOException {
		try (FileChannel file = FileChannel.open(staging, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS)) {
			var output = Channels.newOutputStream(file);
			byte[] buffer = new byte[8192];
			long remaining = length;
			while (remaining > 0) {
				int size = (int) Math.min(buffer.length, remaining);
				int read = data.readNBytes(buffer, 0, size);
				if (read != size) {
					throw new IOException("영수증 파일이 지정한 길이보다 짧습니다.");
				}
				output.write(buffer, 0, read);
				remaining -= read;
			}
			if (data.read() != -1) {
				throw new IOException("영수증 파일이 지정한 길이보다 깁니다.");
			}
			file.force(true);
		}
	}

	private static void requireRegularFile(Path path) throws IOException {
		if (!Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS).isRegularFile()) {
			throw new IOException("영수증 저장 객체가 일반 파일이 아닙니다.");
		}
	}

	private static void deleteAfterFailure(Path path, Throwable failure) {
		try {
			Files.deleteIfExists(path);
		} catch (IOException | RuntimeException cleanupFailure) {
			failure.addSuppressed(cleanupFailure);
		}
	}

	private static FileAttribute<?>[] permissions(Path path, String mode) {
		if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
			return new FileAttribute<?>[] { PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString(mode)) };
		}
		return new FileAttribute<?>[0];
	}

}
