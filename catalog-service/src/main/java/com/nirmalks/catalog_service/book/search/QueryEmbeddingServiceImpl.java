package com.nirmalks.catalog_service.book.search;

import com.nirmalks.catalog_service.book.config.EmbeddingCacheProperties;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Fail-open Redis cache-aside orchestrator for query embeddings. Ensures
 * identical
 * canonical queries feed both cache lookup and EmbeddingModel computation.
 */
@Service
public class QueryEmbeddingServiceImpl implements QueryEmbeddingService {

	private static final Logger logger = LoggerFactory.getLogger(QueryEmbeddingServiceImpl.class);

	private final QueryNormalizer queryNormalizer;

	private final EmbeddingCacheKeyGenerator keyGenerator;

	private final EmbeddingCacheProperties properties;

	private final EmbeddingModel embeddingModel;

	private final StringRedisTemplate redisTemplate;

	private final BookMetrics bookMetrics;

	@Autowired
	public QueryEmbeddingServiceImpl(QueryNormalizer queryNormalizer, EmbeddingCacheKeyGenerator keyGenerator,
			EmbeddingCacheProperties properties, @Autowired(required = false) EmbeddingModel embeddingModel,
			@Autowired(required = false) StringRedisTemplate redisTemplate,
			@Autowired(required = false) BookMetrics bookMetrics) {
		this.queryNormalizer = queryNormalizer;
		this.keyGenerator = keyGenerator;
		this.properties = properties;
		this.embeddingModel = embeddingModel;
		this.redisTemplate = redisTemplate;
		this.bookMetrics = bookMetrics;
	}

	@Override
	public String getOrComputeEmbedding(String query) {
		String normalizedQuery = queryNormalizer.normalize(query);
		if (normalizedQuery.isEmpty()) {
			throw new IllegalArgumentException("Search query must not be blank");
		}

		// When caching is disabled, bypass Redis access and cache validation completely
		if (!properties.isEnabled() || redisTemplate == null) {
			return computeAndFormat(normalizedQuery);
		}

		String cacheKey = keyGenerator.generateKey(normalizedQuery);

		// Stage 1: Mutually exclusive Redis lookup (hit | miss | read.error)
		try {
			String cached = redisTemplate.opsForValue().get(cacheKey);
			if (cached != null) {
				if (EmbeddingVectorFormatter.isValidCachedVector(cached, properties.getDimensions())) {
					if (bookMetrics != null) {
						bookMetrics.incrementEmbeddingCacheHit();
					}
					return cached;
				}
				logger.warn("Corrupted or mismatched-dimension cached embedding detected for key={}; recomputing",
						cacheKey);
				if (bookMetrics != null) {
					bookMetrics.incrementEmbeddingCacheReadError();
				}
			} else if (bookMetrics != null) {
				bookMetrics.incrementEmbeddingCacheMiss();
			}
		} catch (RuntimeException ex) {
			logger.warn("Redis GET failed for query embedding cache (fail-open): {}", ex.getMessage());
			if (bookMetrics != null) {
				bookMetrics.incrementEmbeddingCacheReadError();
			}
		}

		// Stage 2: Compute & validate embedding from EmbeddingModel
		String vectorLiteral = computeAndFormat(normalizedQuery);

		// Stage 3: Synchronous fail-open Redis SET with TTL
		try {
			redisTemplate.opsForValue().set(cacheKey, vectorLiteral, Duration.ofSeconds(properties.getTtlSeconds()));
		} catch (RuntimeException ex) {
			logger.warn("Redis SET failed for query embedding cache (fail-open): {}", ex.getMessage());
			if (bookMetrics != null) {
				bookMetrics.incrementEmbeddingCacheWriteError();
			}
		}

		return vectorLiteral;
	}

	private String computeAndFormat(String normalizedQuery) {
		if (embeddingModel == null) {
			throw new IllegalStateException("EmbeddingModel is not configured");
		}
		if (bookMetrics != null) {
			bookMetrics.incrementEmbeddingCompute();
		}
		float[] vector = embeddingModel.embed(normalizedQuery);
		return EmbeddingVectorFormatter.formatAndValidate(vector, properties.getDimensions());
	}

}
