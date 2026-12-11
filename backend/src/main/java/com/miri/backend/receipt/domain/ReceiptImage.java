package com.miri.backend.receipt.domain;

import java.time.Instant;
import java.util.UUID;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "receipt_image")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class ReceiptImage {

	@EmbeddedId
	private ReceiptImageId id;

	@Column(name = "is_current", nullable = false, columnDefinition = "TINYINT UNSIGNED")
	private byte current;

	@Column(name = "current_receipt_id", insertable = false, updatable = false)
	private Long currentReceiptId;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "storage_key", length = 16)
	private UUID storageKey;

	@Column(name = "content_type", nullable = false, updatable = false, length = 16)
	private String contentType;

	@Column(name = "byte_size", nullable = false, updatable = false, columnDefinition = "INT UNSIGNED")
	private int byteSize;

	@Column(nullable = false, updatable = false, columnDefinition = "INT UNSIGNED")
	private int width;

	@Column(nullable = false, updatable = false, columnDefinition = "INT UNSIGNED")
	private int height;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "upload_request_key", length = 16)
	private UUID uploadRequestKey;

	@JdbcTypeCode(SqlTypes.BINARY)
	@Column(name = "upload_request_hash", length = 32)
	private byte[] uploadRequestHash;

	@Column(name = "uploaded_at", nullable = false, updatable = false)
	private Instant uploadedAt;

	@Column(name = "file_expires_at", nullable = false)
	private Instant fileExpiresAt;

	@Column(name = "detail_expires_at", nullable = false)
	private Instant detailExpiresAt;

	@Column(name = "next_delete_at")
	private Instant nextDeleteAt;

	@Column(name = "file_deleted_at")
	private Instant fileDeletedAt;

	@Column(name = "delete_attempts", nullable = false, columnDefinition = "INT UNSIGNED")
	private long deleteAttempts;

	public ReceiptImage(ReceiptImageId id, UUID storageKey, String contentType, int byteSize, int width, int height,
			UUID requestKey, byte[] requestHash, Instant uploadedAt, Instant fileExpiresAt, Instant detailExpiresAt) {
		this.id = id;
		this.current = 1;
		this.storageKey = storageKey;
		this.contentType = contentType;
		this.byteSize = byteSize;
		this.width = width;
		this.height = height;
		this.uploadRequestKey = requestKey;
		this.uploadRequestHash = requestHash.clone();
		this.uploadedAt = uploadedAt;
		this.fileExpiresAt = fileExpiresAt;
		this.detailExpiresAt = detailExpiresAt;
		this.nextDeleteAt = fileExpiresAt;
	}

	/** 영수증의 현재 리비전인지. 교체되면 거짓이 된다. */
	public boolean isCurrent() {
		return current == 1;
	}

	public boolean isAvailableAt(Instant now) {
		return storageKey != null && now.isBefore(fileExpiresAt);
	}

	public void retire(Instant deleteAfter) {
		this.current = 0;
		if (nextDeleteAt != null && deleteAfter.isBefore(nextDeleteAt)) {
			this.nextDeleteAt = deleteAfter;
		}
	}

	public void markDeleted(Instant now) {
		this.storageKey = null;
		this.fileDeletedAt = now;
		this.nextDeleteAt = null;
	}

	public void rescheduleDeletion(Instant retryAt) {
		this.deleteAttempts++;
		this.nextDeleteAt = retryAt;
	}

	public void purgeUploadRequest() {
		this.uploadRequestKey = null;
		this.uploadRequestHash = null;
	}

}
