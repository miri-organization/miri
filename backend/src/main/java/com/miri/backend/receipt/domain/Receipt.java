package com.miri.backend.receipt.domain;

import java.time.Instant;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "receipt")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Receipt {

	public static final long MAX_REVISION = 0xffff_ffffL;

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "recruitment_id", nullable = false, updatable = false)
	private long recruitmentId;

	@Column(name = "last_revision", nullable = false, columnDefinition = "INT UNSIGNED")
	private long lastRevision;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public Receipt(long recruitmentId, Instant now) {
		this.recruitmentId = recruitmentId;
		this.createdAt = now;
		this.updatedAt = now;
	}

	/** 같은 모집 잠금에서 이 번호로 이미지 행을 생성한다. */
	public long issueRevision(Instant now) {
		this.updatedAt = now;
		return ++lastRevision;
	}

}
