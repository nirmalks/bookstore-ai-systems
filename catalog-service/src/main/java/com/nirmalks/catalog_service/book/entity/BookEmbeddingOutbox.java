package com.nirmalks.catalog_service.book.entity;

import com.nirmalks.catalog_service.book.event.BookEmbeddingAction;
import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "book_embedding_outbox", uniqueConstraints = @UniqueConstraint(name = "uq_book_embedding_outbox_event_id", columnNames = "event_id"))
public class BookEmbeddingOutbox {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "event_id", nullable = false, length = 36)
	private String eventId;

	@Column(name = "book_id", nullable = false)
	private Long bookId;

	@Column(name = "book_version", nullable = false)
	private Long bookVersion;

	@Enumerated(EnumType.STRING)
	@Column(name = "action", nullable = false, length = 20)
	private BookEmbeddingAction action;

	@Enumerated(EnumType.STRING)
	@Column(name = "status", nullable = false, length = 20)
	private BookEmbeddingOutboxStatus status = BookEmbeddingOutboxStatus.PENDING;

	@Column(name = "retry_count", nullable = false)
	private int retryCount = 0;

	@Column(name = "next_retry_at", nullable = false)
	private Instant nextRetryAt = Instant.now();

	@Column(name = "claim_expires_at")
	private Instant claimExpiresAt;

	@Column(name = "last_error", columnDefinition = "TEXT")
	private String lastError;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "published_at")
	private Instant publishedAt;

	public BookEmbeddingOutbox() {
	}

	public BookEmbeddingOutbox(String eventId, Long bookId, Long bookVersion, BookEmbeddingAction action) {
		this.eventId = eventId;
		this.bookId = bookId;
		this.bookVersion = bookVersion;
		this.action = action;
		this.status = BookEmbeddingOutboxStatus.PENDING;
		this.retryCount = 0;
		this.nextRetryAt = Instant.now();
	}

	public Long getId() {
		return id;
	}

	public String getEventId() {
		return eventId;
	}

	public Long getBookId() {
		return bookId;
	}

	public Long getBookVersion() {
		return bookVersion;
	}

	public BookEmbeddingAction getAction() {
		return action;
	}

	public BookEmbeddingOutboxStatus getStatus() {
		return status;
	}

	public void setStatus(BookEmbeddingOutboxStatus status) {
		this.status = status;
	}

	public int getRetryCount() {
		return retryCount;
	}

	public void setRetryCount(int retryCount) {
		this.retryCount = retryCount;
	}

	public Instant getNextRetryAt() {
		return nextRetryAt;
	}

	public void setNextRetryAt(Instant nextRetryAt) {
		this.nextRetryAt = nextRetryAt;
	}

	public Instant getClaimExpiresAt() {
		return claimExpiresAt;
	}

	public void setClaimExpiresAt(Instant claimExpiresAt) {
		this.claimExpiresAt = claimExpiresAt;
	}

	public String getLastError() {
		return lastError;
	}

	public void setLastError(String lastError) {
		this.lastError = lastError;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getPublishedAt() {
		return publishedAt;
	}

	public void setPublishedAt(Instant publishedAt) {
		this.publishedAt = publishedAt;
	}

}
