package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.book.service.BookEmbeddingService;
import com.nirmalks.catalog_service.book.service.impl.BookEmbeddingServiceImpl;
import com.nirmalks.catalog_service.idempotency.repository.ProcessedEventRepository;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * Staged asynchronous embedding processor:
 * <ol>
 * <li>Fast-path idempotency check + short read-only book load.</li>
 * <li>External Ollama embedding generation strictly outside any DB
 * transaction.</li>
 * <li>Short atomic write transaction for processed_events + conditional
 * versioned upsert.</li>
 * </ol>
 */
@Service
public class BookEmbeddingProcessor {

	private static final Logger logger = LoggerFactory.getLogger(BookEmbeddingProcessor.class);

	private final ProcessedEventRepository processedEventRepository;

	private final BookEmbeddingPersistenceService persistenceService;

	private final BookEmbeddingService bookEmbeddingService;

	private final EmbeddingModel embeddingModel;

	private final BookMetrics bookMetrics;

	private final String modelName;

	public BookEmbeddingProcessor(ProcessedEventRepository processedEventRepository,
			BookEmbeddingPersistenceService persistenceService, BookEmbeddingService bookEmbeddingService,
			EmbeddingModel embeddingModel, BookMetrics bookMetrics,
			@Value("${spring.ai.ollama.embedding.options.model:nomic-embed-text}") String modelName) {
		this.processedEventRepository = processedEventRepository;
		this.persistenceService = persistenceService;
		this.bookEmbeddingService = bookEmbeddingService;
		this.embeddingModel = embeddingModel;
		this.bookMetrics = bookMetrics;
		this.modelName = modelName;
	}

	public void process(BookEmbeddingEvent event) {
		// Stage 1: Fast-path optimization + read-only book load
		if (processedEventRepository.existsByEventId(event.eventId())) {
			logger.debug("Duplicate BookEmbeddingEvent fast-path skipped: eventId={}", event.eventId());
			return;
		}

		Optional<Book> bookOpt = persistenceService.loadBookForEmbedding(event.bookId());
		if (bookOpt.isEmpty()) {
			logger.warn("Book {} no longer exists for embedding eventId={}; skipping cleanly", event.bookId(),
					event.eventId());
			return;
		}

		String chunkContent = bookEmbeddingService.buildChunkContent(bookOpt.get());
		if (chunkContent == null || chunkContent.isBlank()) {
			logger.warn("Skipping embedding for bookId={} due to empty chunk content", event.bookId());
			return;
		}

		// Stage 2: External Ollama call strictly outside any DB transaction
		Timer.Sample timerSample = bookMetrics != null ? bookMetrics.startEmbeddingGenerationTimer() : null;
		String vectorString;
		try {
			float[] vector = embeddingModel.embed(chunkContent);
			vectorString = BookEmbeddingServiceImpl.toVectorString(vector);
		} catch (RuntimeException ex) {
			if (bookMetrics != null) {
				bookMetrics.incrementEmbeddingAsyncFailure(event.action());
			}
			logger.error("Embedding generation failed for bookId={}, eventId={}: {}", event.bookId(), event.eventId(),
					ex.getMessage());
			throw ex;
		} finally {
			if (bookMetrics != null && timerSample != null) {
				bookMetrics.stopEmbeddingGenerationTimer(timerSample, event.action());
			}
		}

		// Stage 3: Short atomic DB write (idempotency + conditional version upsert)
		try {
			BookEmbeddingPersistenceService.PersistResult result = persistenceService.persistIfFirstAndNewer(
					event.eventId(), event.bookId(), event.bookVersion(), chunkContent, vectorString, modelName);

			if (result == BookEmbeddingPersistenceService.PersistResult.DUPLICATE_SKIPPED) {
				logger.debug("Duplicate BookEmbeddingEvent caught by atomic insert: eventId={}", event.eventId());
			} else if (result == BookEmbeddingPersistenceService.PersistResult.STALE_SKIPPED) {
				logger.info("Stale BookEmbeddingEvent skipped: bookId={}, eventVersion={}, eventId={}",
						event.bookId(), event.bookVersion(), event.eventId());
			} else {
				logger.info("Persisted async embedding: bookId={}, bookVersion={}, action={}, eventId={}",
						event.bookId(), event.bookVersion(), event.action(), event.eventId());
			}

			if (bookMetrics != null) {
				bookMetrics.incrementEmbeddingAsyncSuccess(event.action());
			}
		} catch (DataIntegrityViolationException ex) {
			// Book was deleted between Stage 1 read and Stage 3 write -> FK violation
			logger.warn("Book {} deleted before embedding persistence (FK violation), skipping eventId={}: {}",
					event.bookId(), event.eventId(), ex.getMessage());
		}
	}

}
