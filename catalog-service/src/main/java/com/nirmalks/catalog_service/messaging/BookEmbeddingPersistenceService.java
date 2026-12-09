package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.config.KafkaTopicConfig;
import com.nirmalks.catalog_service.idempotency.repository.ProcessedEventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

/**
 * Short-lived transactional persistence boundary for book embedding consumers.
 * Keeps
 * database connections isolated from external Ollama inference calls.
 */
@Service
public class BookEmbeddingPersistenceService {

	public enum PersistResult {

		PERSISTED, DUPLICATE_SKIPPED, STALE_SKIPPED

	}

	private final BookRepository bookRepository;

	private final BookEmbeddingRepository bookEmbeddingRepository;

	private final ProcessedEventRepository processedEventRepository;

	public BookEmbeddingPersistenceService(BookRepository bookRepository,
			BookEmbeddingRepository bookEmbeddingRepository, ProcessedEventRepository processedEventRepository) {
		this.bookRepository = bookRepository;
		this.bookEmbeddingRepository = bookEmbeddingRepository;
		this.processedEventRepository = processedEventRepository;
	}

	@Transactional(readOnly = true)
	public Optional<Book> loadBookForEmbedding(Long bookId) {
		Optional<Book> bookWithAuthors = bookRepository.findByIdWithAuthors(bookId);
		if (bookWithAuthors.isEmpty()) {
			return Optional.empty();
		}
		return bookRepository.findByIdWithGenres(bookId);
	}

	@Transactional
	public PersistResult persistIfFirstAndNewer(String eventId, Long bookId, long bookVersion, String chunkContent,
			String vectorString, String modelName) {
		int inserted = processedEventRepository.insertEventIfAbsent(eventId,
				KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS, Instant.now());
		if (inserted == 0) {
			return PersistResult.DUPLICATE_SKIPPED;
		}

		int upserted = bookEmbeddingRepository.upsertEmbeddingIfNewer(bookId, 0, chunkContent, vectorString, modelName,
				bookVersion);
		return upserted > 0 ? PersistResult.PERSISTED : PersistResult.STALE_SKIPPED;
	}

}
