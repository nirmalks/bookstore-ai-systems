package com.nirmalks.catalog_service.book.service.impl;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.search.EmbeddingVectorFormatter;
import com.nirmalks.catalog_service.book.search.QueryEmbeddingService;
import com.nirmalks.catalog_service.book.service.BookEmbeddingService;
import com.nirmalks.catalog_service.genre.entity.Genre;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

@Service
public class BookEmbeddingServiceImpl implements BookEmbeddingService {

	private static final Logger logger = LoggerFactory.getLogger(BookEmbeddingServiceImpl.class);

	private final BookRepository bookRepository;

	private final BookEmbeddingRepository bookEmbeddingRepository;

	private final EmbeddingModel embeddingModel;

	private final String modelName;

	private QueryEmbeddingService queryEmbeddingService;

	public BookEmbeddingServiceImpl(BookRepository bookRepository,
			BookEmbeddingRepository bookEmbeddingRepository,
			EmbeddingModel embeddingModel,
			@Value("${spring.ai.ollama.embedding.options.model:nomic-embed-text}") String modelName) {
		this.bookRepository = bookRepository;
		this.bookEmbeddingRepository = bookEmbeddingRepository;
		this.embeddingModel = embeddingModel;
		this.modelName = modelName;
	}

	@Autowired(required = false)
	public void setQueryEmbeddingService(QueryEmbeddingService queryEmbeddingService) {
		this.queryEmbeddingService = queryEmbeddingService;
	}

	@Override
	@Transactional
	public void generateAndSaveEmbedding(Book book) {
		String content = buildChunkContent(book);
		if (content.isBlank()) {
			logger.warn("Skipping embedding generation for book ID {} due to empty content", book.getId());
			return;
		}

		logger.debug("Generating embedding for book ID: {}, title: '{}' using model: {}", book.getId(), book.getTitle(),
				modelName);
		float[] vector = embeddingModel.embed(content);
		String vectorString = toVectorString(vector);

		bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, content, vectorString, modelName);
		logger.info("Successfully persisted embedding for book ID: {} with model: {}", book.getId(), modelName);
	}

	@Override
	@Transactional
	public int backfillAllEmbeddings() {
		// Two-stage fetch in the same transaction to hydrate both collections without
		// MultipleBagFetchException
		bookRepository.findAllWithAuthors();
		List<Book> books = bookRepository.findAllWithGenres();
		logger.info("Starting embedding backfill for {} books using model: {}", books.size(), modelName);

		int processed = 0;
		for (Book book : books) {
			try {
				generateAndSaveEmbedding(book);
				processed++;
			} catch (Exception e) {
				logger.error("Failed to generate embedding for book ID {}: {}", book.getId(), e.getMessage(), e);
			}
		}

		logger.info("Completed embedding backfill: successfully processed {}/{} books", processed, books.size());
		return processed;
	}

	@Override
	@Transactional(readOnly = true)
	public List<BookSemanticMatch> searchSimilarBooks(String query, boolean inStockOnly, Double maxPrice, int limit) {
		if (query == null || query.isBlank()) {
			return List.of();
		}

		int boundedLimit = Math.min(Math.max(limit, 1), 50);
		logger.debug("Executing semantic search for query: '{}', inStockOnly: {}, maxPrice: {}, limit: {}",
				query, inStockOnly, maxPrice, boundedLimit);

		String queryVectorString = queryEmbeddingService != null
				? queryEmbeddingService.getOrComputeEmbedding(query)
				: toVectorString(embeddingModel.embed(query.trim()));

		return bookEmbeddingRepository.searchSimilarBooks(queryVectorString, modelName, inStockOnly, maxPrice,
				boundedLimit);
	}

	@Override
	public String buildChunkContent(Book book) {
		StringBuilder sb = new StringBuilder();
		if (book.getTitle() != null && !book.getTitle().isBlank()) {
			sb.append("Title: ").append(book.getTitle().trim()).append(". ");
		}
		if (book.getAuthors() != null && !book.getAuthors().isEmpty()) {
			String authors = book.getAuthors().stream()
					.map(author -> {
						if (author == null || author.getName() == null || author.getName().isBlank()) {
							return null;
						}
						if (author.getBio() != null && !author.getBio().isBlank()) {
							return author.getName().trim() + " (" + author.getBio().trim() + ")";
						}
						return author.getName().trim();
					})
					.filter(Objects::nonNull)
					.distinct()
					.collect(Collectors.joining(", "));
			if (!authors.isBlank()) {
				sb.append("Authors: ").append(authors).append(". ");
			}
		}
		if (book.getGenres() != null && !book.getGenres().isEmpty()) {
			String genres = book.getGenres().stream()
					.map(Genre::getName)
					.filter(Objects::nonNull)
					.distinct()
					.collect(Collectors.joining(", "));
			if (!genres.isBlank()) {
				sb.append("Genres: ").append(genres).append(". ");
			}
		}
		if (book.getDescription() != null && !book.getDescription().isBlank()) {
			sb.append("Description: ").append(book.getDescription().trim());
		}
		return sb.toString().trim();
	}

	public static String toVectorString(float[] vector) {
		return EmbeddingVectorFormatter.format(vector);
	}

}
