package com.nirmalks.catalog_service.book.entity;

/**
 * Processing lifecycle statuses for transactional outbox embedding events.
 */
public enum BookEmbeddingOutboxStatus {

	PENDING, PROCESSING, PUBLISHED, FAILED

}
