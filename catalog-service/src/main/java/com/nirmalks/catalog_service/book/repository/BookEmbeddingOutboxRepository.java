package com.nirmalks.catalog_service.book.repository;

import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookEmbeddingOutboxRepository extends JpaRepository<BookEmbeddingOutbox, Long> {

	Optional<BookEmbeddingOutbox> findByEventId(String eventId);

	List<BookEmbeddingOutbox> findByBookIdOrderByIdAsc(Long bookId);

	@Query(value = """
			WITH claimed AS (
			    SELECT id
			    FROM book_embedding_outbox
			    WHERE (status = 'PENDING' AND next_retry_at <= :now)
			       OR (status = 'PROCESSING' AND claim_expires_at < :now)
			    ORDER BY id ASC
			    LIMIT :batchSize
			    FOR UPDATE SKIP LOCKED
			)
			UPDATE book_embedding_outbox o
			SET status = 'PROCESSING',
			    claim_expires_at = :claimExpiresAt
			FROM claimed
			WHERE o.id = claimed.id
			RETURNING o.*
			""", nativeQuery = true)
	List<BookEmbeddingOutbox> claimBatchForProcessing(@Param("now") Instant now,
			@Param("claimExpiresAt") Instant claimExpiresAt, @Param("batchSize") int batchSize);

	@Modifying
	@Query(value = """
			UPDATE book_embedding_outbox
			SET status = 'PUBLISHED',
			    published_at = :publishedAt,
			    claim_expires_at = NULL,
			    last_error = NULL
			WHERE id = :id
			""", nativeQuery = true)
	int markPublished(@Param("id") Long id, @Param("publishedAt") Instant publishedAt);

	@Modifying
	@Query(value = """
			UPDATE book_embedding_outbox
			SET status = 'PENDING',
			    retry_count = :retryCount,
			    next_retry_at = :nextRetryAt,
			    claim_expires_at = NULL,
			    last_error = :lastError
			WHERE id = :id
			""", nativeQuery = true)
	int scheduleRetry(@Param("id") Long id, @Param("retryCount") int retryCount,
			@Param("nextRetryAt") Instant nextRetryAt, @Param("lastError") String lastError);

	@Modifying
	@Query(value = """
			UPDATE book_embedding_outbox
			SET status = 'FAILED',
			    retry_count = :retryCount,
			    claim_expires_at = NULL,
			    last_error = :lastError
			WHERE id = :id
			""", nativeQuery = true)
	int markFailed(@Param("id") Long id, @Param("retryCount") int retryCount, @Param("lastError") String lastError);

}
