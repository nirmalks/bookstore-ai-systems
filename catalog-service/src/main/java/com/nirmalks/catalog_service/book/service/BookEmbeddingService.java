package com.nirmalks.catalog_service.book.service;

import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.entity.Book;

import java.util.List;

public interface BookEmbeddingService {

	/**
	 * Generates a vector embedding for the given book entity and upserts it into the vector store.
	 *
	 * @param book the book entity to embed
	 */
	void generateAndSaveEmbedding(Book book);

	/**
	 * Backfills vector embeddings for all books in the catalog.
	 *
	 * @return the count of successfully processed books
	 */
	int backfillAllEmbeddings();

	/**
	 * Performs a semantic similarity search using pgvector cosine distance.
	 *
	 * @param query user search prompt/query
	 * @param inStockOnly filter to books currently in stock
	 * @param maxPrice optional upper bound on book price
	 * @param limit maximum number of similar matches to return
	 * @return list of semantic matches with calculated cosine similarity scores
	 */
	List<BookSemanticMatch> searchSimilarBooks(String query, boolean inStockOnly, Double maxPrice, int limit);

	String buildChunkContent(Book book);

}
