package com.nirmalks.catalog_service.book.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for Redis query embedding caching and active model identity.
 */
@Component
@ConfigurationProperties(prefix = "search.cache.embedding")
public class EmbeddingCacheProperties {

	private boolean enabled = true;

	private long ttlSeconds = 86400L;

	@Value("${spring.ai.ollama.embedding.options.model:nomic-embed-text}")
	private String model = "nomic-embed-text";

	@Value("${search.embedding.revision:v1}")
	private String revision = "v1";

	@Value("${search.embedding.dimensions:768}")
	private int dimensions = 768;

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public long getTtlSeconds() {
		return ttlSeconds;
	}

	public void setTtlSeconds(long ttlSeconds) {
		this.ttlSeconds = ttlSeconds;
	}

	public String getModel() {
		return model;
	}

	public void setModel(String model) {
		this.model = model;
	}

	public String getRevision() {
		return revision;
	}

	public void setRevision(String revision) {
		this.revision = revision;
	}

	public int getDimensions() {
		return dimensions;
	}

	public void setDimensions(int dimensions) {
		this.dimensions = dimensions;
	}

}
