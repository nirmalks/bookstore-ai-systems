package com.nirmalks.catalog_service.book.summary;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "catalog.summary")
public class BookSummaryProperties {

	private String model = "qwen3:4b";

	private String modelRevision = "v1";

	private String promptRevision = "v1";

	private double temperature = 0.2;

	private boolean cacheEnabled = true;

	private long cacheTtlSeconds = 86400;

	private long timeoutMs = 30000;

	public String getModel() {
		return model;
	}

	public void setModel(String model) {
		this.model = model;
	}

	public String getModelRevision() {
		return modelRevision;
	}

	public void setModelRevision(String modelRevision) {
		this.modelRevision = modelRevision;
	}

	public String getPromptRevision() {
		return promptRevision;
	}

	public void setPromptRevision(String promptRevision) {
		this.promptRevision = promptRevision;
	}

	public double getTemperature() {
		return temperature;
	}

	public void setTemperature(double temperature) {
		this.temperature = temperature;
	}

	public boolean isCacheEnabled() {
		return cacheEnabled;
	}

	public void setCacheEnabled(boolean cacheEnabled) {
		this.cacheEnabled = cacheEnabled;
	}

	public long getCacheTtlSeconds() {
		return cacheTtlSeconds;
	}

	public void setCacheTtlSeconds(long cacheTtlSeconds) {
		this.cacheTtlSeconds = cacheTtlSeconds;
	}

	public long getTimeoutMs() {
		return timeoutMs;
	}

	public void setTimeoutMs(long timeoutMs) {
		this.timeoutMs = timeoutMs;
	}
}
