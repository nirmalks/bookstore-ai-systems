package com.nirmalks.catalog_service.book.search;

/**
 * Retrieves cached query embeddings or computes and stores them on cache
 * miss/error.
 */
public interface QueryEmbeddingService {

	/**
	 * Returns a validated PostgreSQL vector literal for the given query.
	 */
	String getOrComputeEmbedding(String query);

}
