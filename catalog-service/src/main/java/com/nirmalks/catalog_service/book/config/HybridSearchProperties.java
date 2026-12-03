package com.nirmalks.catalog_service.book.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuration properties for hybrid search Reciprocal Rank Fusion (RRF) and vector
 * retrieval.
 */
@Component
@ConfigurationProperties(prefix = "search.hybrid")
public class HybridSearchProperties {

	private boolean enabled = true;

	private int rrfK = 60;

	private double ftsWeight = 1.0;

	private double semanticWeight = 1.0;

	private int candidateLimit = 100;

	private double minSimilarity = 0.35;

	private String modelName = "nomic-embed-text";

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean enabled) {
		this.enabled = enabled;
	}

	public int getRrfK() {
		return rrfK;
	}

	public void setRrfK(int rrfK) {
		this.rrfK = rrfK;
	}

	public double getFtsWeight() {
		return ftsWeight;
	}

	public void setFtsWeight(double ftsWeight) {
		this.ftsWeight = ftsWeight;
	}

	public double getSemanticWeight() {
		return semanticWeight;
	}

	public void setSemanticWeight(double semanticWeight) {
		this.semanticWeight = semanticWeight;
	}

	public int getCandidateLimit() {
		return candidateLimit;
	}

	public void setCandidateLimit(int candidateLimit) {
		this.candidateLimit = candidateLimit;
	}

	public double getMinSimilarity() {
		return minSimilarity;
	}

	public void setMinSimilarity(double minSimilarity) {
		this.minSimilarity = minSimilarity;
	}

	public String getModelName() {
		return modelName;
	}

	public void setModelName(String modelName) {
		this.modelName = modelName;
	}

}
