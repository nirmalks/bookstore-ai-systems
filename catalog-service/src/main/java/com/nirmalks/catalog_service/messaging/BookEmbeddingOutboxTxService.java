package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingOutboxRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Short-lived transactional boundaries for lease-based outbox claiming and
 * state
 * updates, ensuring database locks are never held during Kafka network I/O.
 */
@Service
public class BookEmbeddingOutboxTxService {

	private final BookEmbeddingOutboxRepository outboxRepository;

	public BookEmbeddingOutboxTxService(BookEmbeddingOutboxRepository outboxRepository) {
		this.outboxRepository = outboxRepository;
	}

	@Transactional
	public List<BookEmbeddingOutbox> claimBatch(Instant now, Instant claimExpiresAt, int batchSize) {
		return outboxRepository.claimBatchForProcessing(now, claimExpiresAt, batchSize);
	}

	@Transactional
	public void markPublished(Long outboxId, Instant publishedAt) {
		outboxRepository.markPublished(outboxId, publishedAt);
	}

	@Transactional
	public void scheduleRetry(Long outboxId, int retryCount, Instant nextRetryAt, String lastError) {
		outboxRepository.scheduleRetry(outboxId, retryCount, nextRetryAt, lastError);
	}

	@Transactional
	public void markFailed(Long outboxId, int retryCount, String lastError) {
		outboxRepository.markFailed(outboxId, retryCount, lastError);
	}

}
