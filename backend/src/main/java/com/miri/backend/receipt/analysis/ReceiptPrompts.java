package com.miri.backend.receipt.analysis;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.io.ClassPathResource;

/** 카페 정책 M1의 지점 표시명으로 접수 시 사용할 규칙을 고정한다. 파일 경로는 서버에서만 정한다. */
public final class ReceiptPrompts {

	private static final String ROOT = "receipt/analysis/prompts/";
	private static final String V4 = "receipt-v4";
	private static final String COMMON = V4 + "-common";
	private static final String MEGA = V4 + "-mega";
	private static final String PAIK = V4 + "-paik";
	private static final String STARBUCKS = V4 + "-starbucks";
	private static final Map<String, String> RULES = Map.of(
			MEGA, "mega-mgc.md", PAIK, "paik-dabang.md", STARBUCKS, "starbucks.md");

	private ReceiptPrompts() {
	}

	public static String forCafe(String version, String cafeName) {
		if (!V4.equals(version)) {
			return version;
		}
		// 브랜드 전체 단어만 허용한다. 예를 들어 '스타벅스풍 카페'는 지원 지점이 아니다.
		String brand = cafeName.strip().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
		return switch (brand) {
			case "메가mgc커피", "메가커피" -> MEGA;
			case "빽다방" -> PAIK;
			case "스타벅스", "starbucks" -> STARBUCKS;
			default -> COMMON;
		};
	}

	/** 선점 때에는 변경될 수 있는 지점명을 다시 조회하지 않는다. */
	public static boolean accepts(String version, String pinned) {
		return V4.equals(version) ? COMMON.equals(pinned) || RULES.containsKey(pinned) : version.equals(pinned);
	}

	/** 선택한 버전의 모든 리소스를 기동 때 확인하고, 요청마다 같은 본문을 사용한다. */
	static Map<String, String> load(String version, ClassLoader loader) {
		if ("receipt-v1".equals(version)) {
			return Map.of(version, read("receipt-v1.txt", loader));
		}
		if (!V4.equals(version)) {
			throw new IllegalStateException("Unsupported receipt prompt version");
		}
		String common = read("receipt-v4/common.md", loader);
		Map<String, String> prompts = new HashMap<>();
		prompts.put(COMMON, common);
		RULES.forEach((key, file) -> prompts.put(key, common + "\n\n" + read("receipt-v4/" + file, loader)));
		return Map.copyOf(prompts);
	}

	private static String read(String file, ClassLoader loader) {
		try {
			byte[] bytes = new ClassPathResource(ROOT + file, loader).getContentAsByteArray();
			String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().strip();
			if (text.isEmpty()) {
				throw new IllegalStateException("Empty receipt prompt: " + file);
			}
			return text;
		}
		catch (IOException failure) {
			throw new IllegalStateException("Cannot load receipt prompt: " + file, failure);
		}
	}

}
