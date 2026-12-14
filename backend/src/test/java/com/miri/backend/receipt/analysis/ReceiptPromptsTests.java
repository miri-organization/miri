package com.miri.backend.receipt.analysis;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class ReceiptPromptsTests {

	@ParameterizedTest
	@CsvSource({"메가MGC커피 가천대역점, mega", "메가커피 가천대역점, mega", "메가mgc커피, mega",
			"빽다방 성남가천대역점, paik", "스타벅스 가천대학교점, starbucks", "Starbucks 강남점, starbucks",
			"다른카페 스타벅스점, common", "스타벅스풍 카페, common", "빽다방향, common", "'', common"})
	void selectsOnlyRecognizedBrandWords(String name, String profile) {
		String pinned = ReceiptPrompts.forCafe("receipt-v4", name);
		assertThat(pinned).isEqualTo("receipt-v4-" + profile).hasSizeLessThanOrEqualTo(32);
		assertThat(ReceiptPrompts.accepts("receipt-v4", pinned)).isTrue();
		assertThat(ReceiptPrompts.accepts("receipt-v1", pinned)).isFalse();
	}

	@Test
	void legacyVersionDoesNotNeedMarkdown() {
		String pinned = ReceiptPrompts.forCafe("receipt-v1", "스타벅스 가천대학교점");
		assertThat(pinned).isEqualTo("receipt-v1");
		assertThat(ReceiptPrompts.accepts("receipt-v1", pinned)).isTrue();
		assertThat(ReceiptPrompts.load("receipt-v1", replacing("common.md", null))).containsOnlyKeys("receipt-v1");
	}

	@ParameterizedTest
	@ValueSource(strings = {"receipt-v4", "receipt-v1", "receipt-v4-other", "receipt-v4-mega-extra"})
	void refusesUnpinnedUnknownOrOldJobs(String key) {
		assertThat(ReceiptPrompts.accepts("receipt-v4", key)).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = {"common.md", "mega-mgc.md", "paik-dabang.md", "starbucks.md"})
	void missingFileCannotFallBackToCommon(String file) {
		assertThatThrownBy(() -> ReceiptPrompts.load("receipt-v4", replacing(file, null)))
			.isInstanceOf(IllegalStateException.class).hasMessageContaining(file);
	}

	@Test
	void rejectsBlankAndMalformedUtf8() {
		assertThatThrownBy(() -> ReceiptPrompts.load("receipt-v4", replacing("common.md", "  \n".getBytes(StandardCharsets.UTF_8))))
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("common.md");
		assertThatThrownBy(() -> ReceiptPrompts.load("receipt-v4", replacing("mega-mgc.md", new byte[] {(byte) 0x80})))
			.isInstanceOf(IllegalStateException.class).hasMessageContaining("mega-mgc.md");
	}

	private static ClassLoader replacing(String file, byte[] bytes) {
		return new ClassLoader(ReceiptPrompts.class.getClassLoader()) {
			@Override
			public InputStream getResourceAsStream(String name) {
				if (name.endsWith("/" + file)) {
					return bytes == null ? null : new ByteArrayInputStream(bytes);
				}
				return super.getResourceAsStream(name);
			}
		};
	}

}
