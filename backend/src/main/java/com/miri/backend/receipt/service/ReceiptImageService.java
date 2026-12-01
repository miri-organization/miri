package com.miri.backend.receipt.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import com.miri.backend.global.error.BusinessException;
import com.miri.backend.global.error.ErrorCode;
import com.miri.backend.receipt.dto.ReceiptResponse;
import com.miri.backend.receipt.storage.ReceiptImageStorage;
import com.miri.backend.receipt.storage.ReceiptImageStorage.StorageKey;
import com.miri.backend.receipt.storage.ReceiptImageValidator;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReceiptImageService {

	private final ReceiptImageTransactions transactions;

	private final ReceiptImageStorage storage;

	private final ReceiptImageValidator validator;

	private final Set<StorageKey> uploadsInProgress = ConcurrentHashMap.newKeySet();

	public ReceiptResponse.Registered upload(long memberId, long recruitmentId, long expectedRevision,
			UUID requestKey, MultipartFile file) {
		transactions.checkHost(memberId, recruitmentId);
		byte[] source = validator.readUpload(file);
		byte[] requestHash = fingerprint(expectedRevision, source);
		var replay = transactions.findReplay(recruitmentId, requestKey, requestHash);
		if (replay.isPresent()) {
			return replay.get();
		}

		var image = validator.validate(source);
		StorageKey key = new StorageKey(UUID.randomUUID());
		uploadsInProgress.add(key);
		try {
			publishImage(key, image.bytes());
			ReceiptImageTransactions.Registration result;
			try {
				result = transactions.register(memberId, recruitmentId, expectedRevision, requestKey, requestHash, key,
						image.contentType(), image.bytes().length, image.width(), image.height());
			} catch (RuntimeException failure) {
				compensateRegistrationFailure(recruitmentId, key);
				throw failure;
			}
			if (!result.usesNewFile()) {
				deleteUnreferencedFile(key);
			}
			return result.response();
		} finally {
			uploadsInProgress.remove(key);
		}
	}

	public ReceiptResponse getReceipt(long memberId, long recruitmentId) {
		return transactions.getReceipt(memberId, recruitmentId);
	}

	public Download open(long memberId, long recruitmentId, long revision) {
		var file = transactions.fileFor(memberId, recruitmentId, revision);
		try {
			return new Download(storage.open(file.key()), file.contentType(), file.byteSize());
		} catch (IOException failure) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE);
		}
	}

	boolean canCollect(StorageKey key) {
		return !uploadsInProgress.contains(key) && !transactions.isReferenced(key);
	}

	private void publishImage(StorageKey key, byte[] bytes) {
		try {
			storage.put(key, new ByteArrayInputStream(bytes), bytes.length);
		} catch (IOException failure) {
			throw new BusinessException(ErrorCode.RECEIPT_STORAGE_UNAVAILABLE);
		}
	}

	private void compensateRegistrationFailure(long recruitmentId, StorageKey key) {
		try {
			if (transactions.canDeleteAfterRegistrationFailure(recruitmentId, key)) {
				deleteUnreferencedFile(key);
			}
		} catch (RuntimeException failure) {
			// 결과를 확인하지 못한 파일은 유예 후 정리 작업이 참조를 다시 확인한다.
			log.warn("영수증 등록 결과를 확인하지 못해 파일 정리를 보류했다.");
		}
	}

	private void deleteUnreferencedFile(StorageKey key) {
		try {
			storage.delete(key);
		} catch (IOException failure) {
			log.warn("참조가 없는 영수증 파일을 정리하지 못했다. 정리 작업에서 다시 시도한다.");
		}
	}

	private static byte[] fingerprint(long expectedRevision, byte[] source) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] sourceHash = digest.digest(source);
			digest.update(ByteBuffer.allocate(Long.BYTES).putLong(expectedRevision).array());
			return digest.digest(sourceHash);
		} catch (NoSuchAlgorithmException failure) {
			throw new IllegalStateException("SHA-256 is required", failure);
		}
	}

	public record Download(InputStream stream, String contentType, int byteSize) {
	}

}
