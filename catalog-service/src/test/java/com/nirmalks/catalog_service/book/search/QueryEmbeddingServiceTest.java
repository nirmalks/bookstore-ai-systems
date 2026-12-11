package com.nirmalks.catalog_service.book.search;

import com.nirmalks.catalog_service.book.config.EmbeddingCacheProperties;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class QueryEmbeddingServiceTest {

	@Mock
	private EmbeddingModel embeddingModel;

	@Mock
	private StringRedisTemplate redisTemplate;

	@Mock
	private ValueOperations<String, String> valueOps;

	private EmbeddingCacheProperties properties;

	private QueryNormalizer queryNormalizer;

	private EmbeddingCacheKeyGenerator keyGenerator;

	private SimpleMeterRegistry meterRegistry;

	private QueryEmbeddingServiceImpl service;

	@BeforeEach
	void setUp() {
		properties = new EmbeddingCacheProperties();
		properties.setDimensions(3);
		properties.setTtlSeconds(86400L);
		properties.setModel("nomic-embed-text");
		properties.setRevision("v1");
		properties.setEnabled(true);

		queryNormalizer = new QueryNormalizer();
		keyGenerator = new EmbeddingCacheKeyGenerator(properties);
		meterRegistry = new SimpleMeterRegistry();
		BookMetrics bookMetrics = new BookMetrics(meterRegistry);

		lenient().when(redisTemplate.opsForValue()).thenReturn(valueOps);
		service = new QueryEmbeddingServiceImpl(queryNormalizer, keyGenerator, properties, embeddingModel,
				redisTemplate, bookMetrics);
	}

	@Test
	@DisplayName("Cache hit returns cached vector, skips EmbeddingModel, and increments hit counter")
	void cacheHit_skipsEmbeddingModel() {
		String key = keyGenerator.generateKey("clean code");
		when(valueOps.get(key)).thenReturn("[0.1,0.2,0.3]");

		String result = service.getOrComputeEmbedding("  Clean   Code ");

		assertThat(result).isEqualTo("[0.1,0.2,0.3]");
		verifyNoInteractions(embeddingModel);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.hit.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.miss.total").count()).isZero();
		assertThat(meterRegistry.counter("catalog.search.embedding.compute.total").count()).isZero();
	}

	@Test
	@DisplayName("Cache miss computes canonical embedding, stores with 24h TTL, and increments miss + compute")
	void cacheMiss_computesAndStoresWithTtl() {
		String key = keyGenerator.generateKey("clean code");
		when(valueOps.get(key)).thenReturn(null);
		when(embeddingModel.embed("clean code")).thenReturn(new float[] { 0.4f, 0.5f, 0.6f });

		String result = service.getOrComputeEmbedding("  CLEAN   Code ");

		assertThat(result).isEqualTo("[0.4,0.5,0.6]");
		verify(embeddingModel).embed("clean code");
		verify(valueOps).set(key, "[0.4,0.5,0.6]", Duration.ofSeconds(86400L));
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.miss.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.compute.total").count()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("Equivalent normalized queries produce identical keys, and different revisions produce different keys")
	void cacheKey_normalizationAndRevision() {
		String k1 = keyGenerator.generateKey(queryNormalizer.normalize("  Clean   Code "));
		String k2 = keyGenerator.generateKey(queryNormalizer.normalize("clean code"));
		assertThat(k1).isEqualTo(k2).startsWith("catalog:emb:v1:nomic-embed-text:v1:");

		properties.setRevision("v2");
		String k3 = keyGenerator.generateKey(queryNormalizer.normalize("clean code"));
		assertThat(k3).isNotEqualTo(k1).startsWith("catalog:emb:v1:nomic-embed-text:v2:");
	}

	@Test
	@DisplayName("Redis GET failure fails open to EmbeddingModel and increments read.error (not miss)")
	void redisGetFailure_failsOpenAndIncrementsReadError() {
		when(valueOps.get(anyString())).thenThrow(new RedisConnectionFailureException("Redis down"));
		when(embeddingModel.embed("distributed systems")).thenReturn(new float[] { 0.1f, 0.2f, 0.3f });

		String result = service.getOrComputeEmbedding("distributed systems");

		assertThat(result).isEqualTo("[0.1,0.2,0.3]");
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.read.error.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.miss.total").count()).isZero();
		assertThat(meterRegistry.counter("catalog.search.embedding.compute.total").count()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("Redis SET failure does not fail search and increments write.error (not read.error)")
	void redisSetFailure_returnsEmbeddingAndIncrementsWriteError() {
		when(valueOps.get(anyString())).thenReturn(null);
		when(embeddingModel.embed("microservices")).thenReturn(new float[] { 0.1f, 0.2f, 0.3f });
		doThrow(new RedisConnectionFailureException("Redis write timeout")).when(valueOps)
			.set(anyString(), anyString(), any(Duration.class));

		String result = service.getOrComputeEmbedding("microservices");

		assertThat(result).isEqualTo("[0.1,0.2,0.3]");
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.miss.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.write.error.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.read.error.total").count()).isZero();
	}

	@Test
	@DisplayName("Corrupted cached vector triggers read.error, recomputation, and replacement")
	void corruptedCachedVector_recomputesAndReplaces() {
		String key = keyGenerator.generateKey("refactoring");
		when(valueOps.get(key)).thenReturn("[0.1,invalid,0.3]");
		when(embeddingModel.embed("refactoring")).thenReturn(new float[] { 0.7f, 0.8f, 0.9f });

		String result = service.getOrComputeEmbedding("refactoring");

		assertThat(result).isEqualTo("[0.7,0.8,0.9]");
		verify(valueOps).set(key, "[0.7,0.8,0.9]", Duration.ofSeconds(86400L));
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.read.error.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.hit.total").count()).isZero();
	}

	@Test
	@DisplayName("Wrong vector dimensions in cache trigger read.error, recomputation, and replacement")
	void wrongDimensionCachedVector_recomputesAndReplaces() {
		String key = keyGenerator.generateKey("refactoring");
		when(valueOps.get(key)).thenReturn("[0.1,0.2]"); // expected 3 dims
		when(embeddingModel.embed("refactoring")).thenReturn(new float[] { 0.7f, 0.8f, 0.9f });

		String result = service.getOrComputeEmbedding("refactoring");

		assertThat(result).isEqualTo("[0.7,0.8,0.9]");
		verify(valueOps).set(key, "[0.7,0.8,0.9]", Duration.ofSeconds(86400L));
		assertThat(meterRegistry.counter("catalog.search.embedding.cache.read.error.total").count()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("Malformed Ollama response is rejected and never stored in Redis")
	void malformedOllamaResponse_rejectedAndNotCached() {
		when(valueOps.get(anyString())).thenReturn(null);
		when(embeddingModel.embed("bad response")).thenReturn(new float[] { 0.1f, Float.NaN, 0.3f });

		assertThatThrownBy(() -> service.getOrComputeEmbedding("bad response"))
			.isInstanceOf(IllegalStateException.class);
		verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
	}

	@Test
	@DisplayName("Cache disabled bypasses Redis access and validation completely")
	void cacheDisabled_bypassesRedis() {
		properties.setEnabled(false);
		when(embeddingModel.embed("clean code")).thenReturn(new float[] { 0.2f, 0.3f, 0.4f });

		String result = service.getOrComputeEmbedding("Clean Code");

		assertThat(result).isEqualTo("[0.2,0.3,0.4]");
		verifyNoInteractions(redisTemplate);
		assertThat(meterRegistry.counter("catalog.search.embedding.compute.total").count()).isEqualTo(1.0);
	}

	@Test
	@DisplayName("EmbeddingModel failure propagates so callers can trigger HYBRID->FTS fallback or 503")
	void embeddingModelFailure_propagates() {
		when(valueOps.get(anyString())).thenReturn(null);
		when(embeddingModel.embed("outage")).thenThrow(new RuntimeException("Ollama down"));

		assertThatThrownBy(() -> service.getOrComputeEmbedding("outage")).isInstanceOf(RuntimeException.class)
			.hasMessageContaining("Ollama down");
		verify(valueOps, never()).set(anyString(), anyString(), any(Duration.class));
	}

}
