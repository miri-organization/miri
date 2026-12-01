package com.miri.backend.receipt;

import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.unit.DataSize;

@ConfigurationProperties("miri.receipt")
public record ReceiptImageProperties(Path storageRoot, DataSize maxFileSize, int minWidth, int minHeight, int maxSide,
		long maxPixels, Duration imageRetention, Duration detailRetention, Duration terminalRetention,
		Duration replacementGrace, Duration orphanGrace, Duration deleteRetryDelay, int cleanupBatchSize,
		int maxExternalAttempts, int imageProcessingConcurrency) {

	public ReceiptImageProperties {
		Objects.requireNonNull(storageRoot, "Receipt storage root is required");
		long maxBytes = maxFileSize.toBytes();
		// 배포 설정으로 한도를 강화할 수 있다. V8의 저장 범위를 넓히는 변경은 마이그레이션과 함께 한다.
		if (maxBytes < 1 || maxBytes > 5_242_880 || minWidth < 128 || minHeight < 64
				|| maxSide < Math.max(minWidth, minHeight) || maxSide > 6000
				|| maxPixels < (long) minWidth * minHeight || maxPixels > 12_000_000) {
			throw new IllegalArgumentException("Receipt image limits must fit the V8 storage constraints");
		}
		if (imageRetention.compareTo(detailRetention) > 0 || !positive(imageRetention)
				|| !positive(terminalRetention) || !positive(replacementGrace) || !positive(orphanGrace)
				|| !positive(deleteRetryDelay) || cleanupBatchSize < 1 || maxExternalAttempts < 1) {
			throw new IllegalArgumentException("Invalid receipt retention or cleanup settings");
		}
		if (imageProcessingConcurrency < 1) {
			throw new IllegalArgumentException("Receipt image processing concurrency must be positive");
		}
	}

	public int maxBytes() {
		return Math.toIntExact(maxFileSize.toBytes());
	}

	private static boolean positive(Duration duration) {
		return !duration.isZero() && !duration.isNegative();
	}

}
