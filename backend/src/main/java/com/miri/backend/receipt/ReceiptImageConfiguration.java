package com.miri.backend.receipt;

import java.io.IOException;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import com.miri.backend.receipt.storage.LocalReceiptImageStorage;
import com.miri.backend.receipt.storage.ReceiptImageValidator;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ReceiptImageProperties.class)
public class ReceiptImageConfiguration {

	@Bean
	LocalReceiptImageStorage receiptImageStorage(ReceiptImageProperties properties) throws IOException {
		return new LocalReceiptImageStorage(properties.storageRoot());
	}

	@Bean
	ReceiptImageValidator receiptImageValidator(ReceiptImageProperties properties) {
		return new ReceiptImageValidator(properties.maxBytes(), properties.minWidth(), properties.minHeight(),
				properties.maxSide(), properties.maxPixels());
	}

	@Configuration(proxyBeanMethods = false)
	@EnableScheduling
	@ConditionalOnProperty(name = "miri.receipt.cleanup-enabled", matchIfMissing = true)
	static class SchedulingConfiguration {
	}

}
