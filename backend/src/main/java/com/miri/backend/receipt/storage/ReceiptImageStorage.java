package com.miri.backend.receipt.storage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.UUID;

public interface ReceiptImageStorage {

	/** 지정한 길이의 새 객체를 게시한다. 입력 스트림은 호출자가 닫는다. */
	void put(StorageKey key, InputStream data, long length) throws IOException;

	/** 반환한 스트림은 호출자가 닫는다. */
	InputStream open(StorageKey key) throws IOException;

	/** 객체가 이미 없어도 성공한다. */
	void delete(StorageKey key) throws IOException;

	record StorageKey(UUID value) {

		public StorageKey {
			Objects.requireNonNull(value);
			if (value.version() != 4 || value.variant() != 2) {
				throw new IllegalArgumentException("영수증 저장 키에는 UUIDv4를 사용해야 합니다.");
			}
		}

	}

}
