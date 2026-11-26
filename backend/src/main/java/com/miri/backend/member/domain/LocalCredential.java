package com.miri.backend.member.domain;

import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapsId;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "local_credential")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LocalCredential extends BaseTimeEntity {

	@Id
	private Long memberId;

	@MapsId
	@OneToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "member_id")
	private Member member;

	@Column(name = "password_hash", nullable = false, length = 255)
	private String passwordHash;

	private LocalCredential(Member member, String passwordHash) {
		Assert.notNull(member, "member must not be null");
		Assert.hasText(passwordHash, "passwordHash must not be blank");
		this.member = member;
		this.passwordHash = passwordHash;
	}

	public static LocalCredential create(Member member, String passwordHash) {
		return new LocalCredential(member, passwordHash);
	}

}
