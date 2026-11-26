package com.miri.backend.member.domain;

import org.springframework.util.Assert;

import com.miri.backend.global.entity.BaseTimeEntity;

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
@Table(name = "member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member extends BaseTimeEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, length = 254)
	private String email;

	@Column(name = "email_verified", nullable = false)
	private boolean emailVerified;

	@Column(nullable = false, length = 20)
	private String nickname;

	private Member(String email, String nickname) {
		Assert.hasText(email, "email must not be blank");
		Assert.hasText(nickname, "nickname must not be blank");
		this.email = email;
		this.emailVerified = false;
		this.nickname = nickname;
	}

	public static Member create(String email, String nickname) {
		return new Member(email, nickname);
	}

	public void changeNickname(String nickname) {
		Assert.hasText(nickname, "nickname must not be blank");
		this.nickname = nickname;
	}

}
