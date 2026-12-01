package com.miri.backend.receipt.domain;

import java.io.Serializable;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;

@Embeddable
public record ReceiptImageId(
		@Column(name = "receipt_id") long receiptId,
		@Column(name = "revision", columnDefinition = "INT UNSIGNED") long revision) implements Serializable {
}
