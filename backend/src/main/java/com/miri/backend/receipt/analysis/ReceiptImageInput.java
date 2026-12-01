package com.miri.backend.receipt.analysis;

import java.util.Arrays;
import java.util.Objects;
import java.util.Set;

/**
 * 분석기에 전달하는 입력(계약서 §3). Task 8-3에서 검증·재인코딩한 크롭본과 접수 시 고정한 지시문 버전만 담는다.
 *
 * <p>이미지 바이트는 생성 시와 조회 시 복사해 외부 변경을 막는다. {@link #toString()}은 이미지 내용을 출력하지
 * 않는다.
 *
 * @param imageBytes 저장된 JPEG 또는 PNG 바이트
 * @param mediaType {@code image/jpeg} 또는 {@code image/png}
 * @param schemaVersion 요청할 추출 스키마 버전. 현재 {@code 1}만 허용한다
 * @param promptVersion 지시문 버전. {@code receipt_analysis.prompt_version VARCHAR(32)}에 맞춰 1~32자
 */
public record ReceiptImageInput(byte[] imageBytes, String mediaType, int schemaVersion, String promptVersion) {

	public static final Set<String> MEDIA_TYPES = Set.of("image/jpeg", "image/png");

	public static final int MAX_PROMPT_VERSION_LENGTH = 32;

	public ReceiptImageInput {
		Objects.requireNonNull(imageBytes, "imageBytes");
		Objects.requireNonNull(mediaType, "mediaType");
		Objects.requireNonNull(promptVersion, "promptVersion");
		if (imageBytes.length == 0) {
			throw new IllegalArgumentException("Receipt image must not be empty");
		}
		if (!MEDIA_TYPES.contains(mediaType)) {
			throw new IllegalArgumentException("Unsupported receipt image media type");
		}
		if (schemaVersion != ReceiptExtractionV1.SCHEMA_VERSION) {
			throw new IllegalArgumentException("Unsupported receipt extraction schema version");
		}
		if (promptVersion.isBlank() || promptVersion.length() > MAX_PROMPT_VERSION_LENGTH) {
			throw new IllegalArgumentException("Prompt version must be 1 to 32 characters");
		}
		imageBytes = imageBytes.clone();
	}

	@Override
	public byte[] imageBytes() {
		return imageBytes.clone();
	}

	@Override
	public boolean equals(Object other) {
		return other instanceof ReceiptImageInput that && Arrays.equals(imageBytes, that.imageBytes)
				&& mediaType.equals(that.mediaType) && schemaVersion == that.schemaVersion
				&& promptVersion.equals(that.promptVersion);
	}

	@Override
	public int hashCode() {
		return Objects.hash(Arrays.hashCode(imageBytes), mediaType, schemaVersion, promptVersion);
	}

	@Override
	public String toString() {
		return "ReceiptImageInput[imageBytes=" + imageBytes.length + " bytes, mediaType=" + mediaType
				+ ", schemaVersion=" + schemaVersion + ", promptVersion=" + promptVersion + "]";
	}

}
