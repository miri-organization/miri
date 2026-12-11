package com.miri.backend.receipt.comparison;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

import com.miri.backend.participation.domain.OrderCombination;

/**
 * 비교 대상 연결 키(계약서 §1 {@code comparison_item.target_key}).
 *
 * <p>UTF-8 문자열 {@code menuId:optionId1,optionId2,…}(옵션 없으면 {@code menuId:}, 옵션은 숫자 오름차순)의 SHA-256이다.
 * 외부 표현은 소문자 16진수 64자이며 DB에는 {@link #bytes()}의 32바이트로 저장한다. 소문자 16진수의 사전순은 바이트의
 * 부호 없는 순서와 같으므로 {@link #compareTo}를 비교 항목 정렬에 쓴다.
 */
public record TargetKey(String hex) implements Comparable<TargetKey> {

	private static final HexFormat HEX = HexFormat.of();

	public TargetKey {
		Objects.requireNonNull(hex, "hex");
		if (!hex.matches("[0-9a-f]{64}")) {
			throw new IllegalArgumentException("Target key must be 64 lowercase hex characters");
		}
	}

	public static TargetKey of(OrderCombination combination) {
		return new TargetKey(HEX.formatHex(sha256(source(combination))));
	}

	/** 해시 입력 문자열. 옵션 ID는 다시 숫자 오름차순으로 정렬해 호출자의 정렬 여부와 무관하게 같은 키를 만든다. */
	static String source(OrderCombination combination) {
		Objects.requireNonNull(combination.menuId(), "menuId");
		List<Long> sorted = combination.optionIds().stream().sorted().toList();
		return combination.menuId() + ":" + sorted.stream().map(String::valueOf).collect(Collectors.joining(","));
	}

	public byte[] bytes() {
		return HEX.parseHex(hex);
	}

	@Override
	public int compareTo(TargetKey other) {
		return hex.compareTo(other.hex);
	}

	private static byte[] sha256(String value) {
		try {
			return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 is required by the Java platform", ex);
		}
	}

}
