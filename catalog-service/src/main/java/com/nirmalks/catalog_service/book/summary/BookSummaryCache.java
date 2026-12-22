package com.nirmalks.catalog_service.book.summary;

import java.time.Duration;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.CachedBookSummary;

import io.micrometer.core.instrument.MeterRegistry;
import jakarta.validation.Validator;

/**
 * Fail-open Redis cache for {@link CachedBookSummary}.
 * Any Redis read/write failure or deserialization/validation error on cached
 * data
 * is logged, metered, and treated as a cache miss so search/summary requests
 * never fail with 500.
 */
@Component
public class BookSummaryCache {

	private static final Logger log = LoggerFactory.getLogger(BookSummaryCache.class);

	private static final String CACHE_ERROR_METRIC = "catalog.llm.summary.cache.error.total";

	private final StringRedisTemplate redisTemplate;

	private final ObjectMapper objectMapper;

	private final Validator validator;

	private final BookSummaryProperties properties;

	private final MeterRegistry meterRegistry;

	public BookSummaryCache(StringRedisTemplate redisTemplate, ObjectMapper objectMapper, Validator validator,
			BookSummaryProperties properties, MeterRegistry meterRegistry) {
		this.redisTemplate = redisTemplate;
		this.objectMapper = objectMapper;
		this.validator = validator;
		this.properties = properties;
		this.meterRegistry = meterRegistry;
	}

	public Optional<CachedBookSummary> get(String cacheKey) {
		if (!properties.isCacheEnabled()) {
			return Optional.empty();
		}

		final String raw;
		try {
			raw = redisTemplate.opsForValue().get(cacheKey);
		} catch (Exception ex) {
			log.warn("Redis GET failed for summary key [{}], failing open: {}", cacheKey, ex.getMessage());
			incrementCacheError("read");
			return Optional.empty();
		}

		if (raw == null || raw.isBlank()) {
			return Optional.empty();
		}

		try {
			CachedBookSummary cached = objectMapper.readValue(raw, CachedBookSummary.class);
			if (cached == null || cached.response() == null || cached.modelName() == null
					|| cached.generatedAt() == null || !validator.validate(cached.response()).isEmpty()) {
				log.warn("Corrupted or invalid cached summary payload for key [{}], treating as miss", cacheKey);
				incrementCacheError("read");
				return Optional.empty();
			}
			return Optional.of(cached);
		} catch (Exception ex) {
			log.warn("Failed to deserialize cached summary for key [{}], treating as miss: {}", cacheKey,
					ex.getMessage());
			incrementCacheError("read");
			return Optional.empty();
		}
	}

	public void put(String cacheKey, CachedBookSummary value) {
		if (!properties.isCacheEnabled()) {
			return;
		}
		try {
			String payload = objectMapper.writeValueAsString(value);
			redisTemplate.opsForValue().set(cacheKey, payload, Duration.ofSeconds(properties.getCacheTtlSeconds()));
		} catch (Exception ex) {
			log.warn("Redis SET failed for summary key [{}], failing open: {}", cacheKey, ex.getMessage());
			incrementCacheError("write");
		}
	}

	private void incrementCacheError(String operation) {
		meterRegistry.counter(CACHE_ERROR_METRIC, "operation", operation).increment();
	}
}
