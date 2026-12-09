package com.nirmalks.catalog_service.book.event;

import java.time.Instant;

/**
 * Kafka event payload requesting asynchronous embedding generation/update for a
 * catalog
 * book.
 */
public record BookEmbeddingEvent(String eventId, Long bookId, Long bookVersion, BookEmbeddingAction action,
		Instant occurredAt) {

}
