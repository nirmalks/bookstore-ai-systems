package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.config.KafkaTopicConfig;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Lease-based outbox relay that claims pending/expired-lease rows in a short
 * transaction, publishes keyed events to Kafka outside any DB transaction, and
 * updates
 * outbox status based on broker acknowledgement.
 */
@Component
@ConditionalOnProperty(name = "embedding.outbox.enabled", havingValue = "true", matchIfMissing = true)
public class BookEmbeddingOutboxRelay {

	private static final Logger logger = LoggerFactory.getLogger(BookEmbeddingOutboxRelay.class);

	private final BookEmbeddingOutboxTxService outboxTxService;

	private final KafkaTemplate<String, BookEmbeddingEvent> bookEmbeddingKafkaTemplate;

	private final BookMetrics bookMetrics;

	private final int batchSize;

	private final long leaseSeconds;

	private final long publishTimeoutMs;

	private final int maxRetries;

	private final long baseBackoffSeconds;

	public BookEmbeddingOutboxRelay(BookEmbeddingOutboxTxService outboxTxService,
			KafkaTemplate<String, BookEmbeddingEvent> bookEmbeddingKafkaTemplate,
			BookMetrics bookMetrics,
			@Value("${embedding.outbox.batch-size:20}") int batchSize,
			@Value("${embedding.outbox.lease-seconds:60}") long leaseSeconds,
			@Value("${embedding.outbox.publish-timeout-ms:5000}") long publishTimeoutMs,
			@Value("${embedding.outbox.max-retries:5}") int maxRetries,
			@Value("${embedding.outbox.base-backoff-seconds:5}") long baseBackoffSeconds) {
		this.outboxTxService = outboxTxService;
		this.bookEmbeddingKafkaTemplate = bookEmbeddingKafkaTemplate;
		this.bookMetrics = bookMetrics;
		this.batchSize = batchSize;
		this.leaseSeconds = leaseSeconds;
		this.publishTimeoutMs = publishTimeoutMs;
		this.maxRetries = maxRetries;
		this.baseBackoffSeconds = baseBackoffSeconds;
	}

	@Scheduled(fixedDelayString = "${embedding.outbox.poll-interval-ms:2000}")
	public void publishPendingEvents() {
		Instant now = Instant.now();
		List<BookEmbeddingOutbox> claimed = outboxTxService.claimBatch(now, now.plusSeconds(leaseSeconds), batchSize);
		if (claimed.isEmpty()) {
			return;
		}

		for (BookEmbeddingOutbox outbox : claimed) {
			publishSingle(outbox);
		}
	}

	void publishSingle(BookEmbeddingOutbox outbox) {
		BookEmbeddingEvent event = new BookEmbeddingEvent(outbox.getEventId(), outbox.getBookId(),
				outbox.getBookVersion(), outbox.getAction(),
				outbox.getCreatedAt() != null ? outbox.getCreatedAt() : Instant.now());

		try {
			bookEmbeddingKafkaTemplate
					.send(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS, String.valueOf(outbox.getBookId()), event)
					.get(publishTimeoutMs, TimeUnit.MILLISECONDS);

			outboxTxService.markPublished(outbox.getId(), Instant.now());
			if (bookMetrics != null) {
				bookMetrics.incrementOutboxPublishSuccess();
			}
			logger.debug("Published BookEmbeddingEvent eventId={}, bookId={}, version={}", outbox.getEventId(),
					outbox.getBookId(), outbox.getBookVersion());
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			handlePublishFailure(outbox, ex);
		} catch (Exception ex) {
			handlePublishFailure(outbox, ex);
		}
	}

	private void handlePublishFailure(BookEmbeddingOutbox outbox, Exception ex) {
		if (bookMetrics != null) {
			bookMetrics.incrementOutboxPublishFailure();
		}
		int nextRetryCount = outbox.getRetryCount() + 1;
		String errorMessage = truncateError(ex.getMessage());

		if (nextRetryCount > maxRetries) {
			logger.error("Outbox eventId={} for bookId={} exceeded max retries ({}); marking FAILED: {}",
					outbox.getEventId(), outbox.getBookId(), maxRetries, errorMessage);
			outboxTxService.markFailed(outbox.getId(), nextRetryCount, errorMessage);
			return;
		}

		long delaySeconds = baseBackoffSeconds * (1L << Math.min(nextRetryCount - 1, 10));
		Instant nextRetryAt = Instant.now().plusSeconds(delaySeconds);
		logger.warn("Outbox publish failed for eventId={}, bookId={} (attempt {}/{}), retrying at {}: {}",
				outbox.getEventId(), outbox.getBookId(), nextRetryCount, maxRetries, nextRetryAt, errorMessage);
		outboxTxService.scheduleRetry(outbox.getId(), nextRetryCount, nextRetryAt, errorMessage);
	}

	private String truncateError(String message) {
		if (message == null || message.isBlank()) {
			return "Unknown Kafka publish error";
		}
		return message.length() <= 1000 ? message : message.substring(0, 1000);
	}

}
