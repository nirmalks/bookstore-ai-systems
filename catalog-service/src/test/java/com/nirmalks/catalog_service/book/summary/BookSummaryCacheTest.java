package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import com.nirmalks.catalog_service.book.dto.BookThemesLlmResponse;
import com.nirmalks.catalog_service.book.dto.CachedBookSummary;
import com.nirmalks.catalog_service.book.dto.DifficultyLevel;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.validation.Validation;

class BookSummaryCacheTest {

	private StringRedisTemplate redisTemplate;

	private ValueOperations<String, String> valueOps;

	private ObjectMapper objectMapper;

	private BookSummaryProperties properties;

	private SimpleMeterRegistry meterRegistry;

	private BookSummaryCache cache;

	@SuppressWarnings("unchecked")
	@BeforeEach
	void setUp() {
		redisTemplate = mock(StringRedisTemplate.class);
		valueOps = mock(ValueOperations.class);
		when(redisTemplate.opsForValue()).thenReturn(valueOps);

		objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
		properties = new BookSummaryProperties();
		meterRegistry = new SimpleMeterRegistry();

		cache = new BookSummaryCache(
				redisTemplate,
				objectMapper,
				Validation.buildDefaultValidatorFactory().getValidator(),
				properties,
				meterRegistry);
	}

	@Test
	void returnsCachedSummaryPreservingOriginalGeneratedAt() throws Exception {
		Instant originalTime = Instant.parse("2026-12-01T10:15:30Z");
		CachedBookSummary entry = new CachedBookSummary(validResponse(), "qwen3:4b", originalTime);
		when(valueOps.get("key-1")).thenReturn(objectMapper.writeValueAsString(entry));

		Optional<CachedBookSummary> result = cache.get("key-1");

		assertThat(result).isPresent();
		assertThat(result.get().generatedAt()).isEqualTo(originalTime);
		assertThat(result.get().modelName()).isEqualTo("qwen3:4b");
	}

	@Test
	void treatsCorruptedJsonAsMissAndIncrementsReadErrorMetric() {
		when(valueOps.get("key-corrupt")).thenReturn("{not-valid-json");

		Optional<CachedBookSummary> result = cache.get("key-corrupt");

		assertThat(result).isEmpty();
		assertThat(meterRegistry.counter("catalog.llm.summary.cache.error.total", "operation", "read").count())
				.isEqualTo(1.0);
	}

	@Test
	void failsOpenOnRedisGetAndSetExceptions() {
		when(valueOps.get("key-err")).thenThrow(new RedisConnectionFailureException("Connection refused"));

		Optional<CachedBookSummary> getResult = cache.get("key-err");
		assertThat(getResult).isEmpty();
		assertThat(meterRegistry.counter("catalog.llm.summary.cache.error.total", "operation", "read").count())
				.isEqualTo(1.0);

		doThrow(new RedisConnectionFailureException("Connection refused"))
				.when(valueOps).set(eq("key-err"), any(), eq(Duration.ofSeconds(86400)));

		cache.put("key-err", new CachedBookSummary(validResponse(), "qwen3:4b", Instant.now()));
		assertThat(meterRegistry.counter("catalog.llm.summary.cache.error.total", "operation", "write").count())
				.isEqualTo(1.0);
	}

	@Test
	void writesWithConfiguredTtlAndBypassesRedisWhenDisabled() {
		CachedBookSummary entry = new CachedBookSummary(validResponse(), "qwen3:4b", Instant.now());
		cache.put("key-ttl", entry);
		verify(valueOps).set(eq("key-ttl"), any(), eq(Duration.ofSeconds(86400)));

		properties.setCacheEnabled(false);
		assertThat(cache.get("key-disabled")).isEmpty();
		cache.put("key-disabled", entry);
		verifyNoMoreInteractions(valueOps);
	}

	private BookThemesLlmResponse validResponse() {
		return new BookThemesLlmResponse(
				"A guide to software craftsmanship.",
				List.of("Clean Code", "Testing"),
				"Software engineers",
				DifficultyLevel.INTERMEDIATE,
				List.of("Write small functions", "Refactor continuously"));
	}
}
