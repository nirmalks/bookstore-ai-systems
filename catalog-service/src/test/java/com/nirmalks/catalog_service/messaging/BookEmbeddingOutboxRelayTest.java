package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import com.nirmalks.catalog_service.book.event.BookEmbeddingAction;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.config.KafkaTopicConfig;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookEmbeddingOutboxRelayTest {

	@Mock
	private BookEmbeddingOutboxTxService outboxTxService;

	@Mock
	private KafkaTemplate<String, BookEmbeddingEvent> bookEmbeddingKafkaTemplate;

	private SimpleMeterRegistry meterRegistry;

	private BookEmbeddingOutboxRelay relay;

	@BeforeEach
	void setUp() {
		meterRegistry = new SimpleMeterRegistry();
		BookMetrics bookMetrics = new BookMetrics(meterRegistry);
		relay = new BookEmbeddingOutboxRelay(outboxTxService, bookEmbeddingKafkaTemplate, bookMetrics, 20, 60L, 5000L,
				3, 5L);
	}

	@Test
	@DisplayName("publishPendingEvents does nothing when no outbox rows are claimed")
	void publishPendingEvents_emptyBatch_noOp() {
		when(outboxTxService.claimBatch(any(Instant.class), any(Instant.class), eq(20))).thenReturn(List.of());

		relay.publishPendingEvents();

		verifyNoInteractions(bookEmbeddingKafkaTemplate);
		verify(outboxTxService, never()).markPublished(anyLong(), any());
	}

	@Test
	@DisplayName("publishPendingEvents sends keyed event and marks outbox PUBLISHED on ack")
	@SuppressWarnings("unchecked")
	void publishPendingEvents_ackSuccess_marksPublished() {
		BookEmbeddingOutbox outbox = new BookEmbeddingOutbox("evt-1", 42L, 1L, BookEmbeddingAction.CREATED);
		ReflectionTestUtils.setField(outbox, "id", 10L);

		when(outboxTxService.claimBatch(any(Instant.class), any(Instant.class), eq(20))).thenReturn(List.of(outbox));
		CompletableFuture<SendResult<String, BookEmbeddingEvent>> future = CompletableFuture.completedFuture(null);
		when(bookEmbeddingKafkaTemplate.send(eq(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS), eq("42"),
				any(BookEmbeddingEvent.class)))
			.thenReturn(future);

		relay.publishPendingEvents();

		verify(outboxTxService).markPublished(eq(10L), any(Instant.class));
		verify(outboxTxService, never()).scheduleRetry(anyLong(), anyInt(), any(), any());
	}

	@Test
	@DisplayName("publishPendingEvents schedules backoff retry when Kafka send fails below maxRetries")
	void publishPendingEvents_sendFailure_schedulesRetry() {
		BookEmbeddingOutbox outbox = new BookEmbeddingOutbox("evt-2", 42L, 2L, BookEmbeddingAction.UPDATED);
		ReflectionTestUtils.setField(outbox, "id", 11L);
		outbox.setRetryCount(0);

		when(outboxTxService.claimBatch(any(Instant.class), any(Instant.class), eq(20))).thenReturn(List.of(outbox));
		CompletableFuture<SendResult<String, BookEmbeddingEvent>> failedFuture = new CompletableFuture<>();
		failedFuture.completeExceptionally(new RuntimeException("Broker unavailable"));
		when(bookEmbeddingKafkaTemplate.send(eq(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS), eq("42"),
				any(BookEmbeddingEvent.class)))
			.thenReturn(failedFuture);

		relay.publishPendingEvents();

		verify(outboxTxService).scheduleRetry(eq(11L), eq(1), any(Instant.class), contains("Broker unavailable"));
		verify(outboxTxService, never()).markPublished(anyLong(), any());
		verify(outboxTxService, never()).markFailed(anyLong(), anyInt(), any());
	}

	@Test
	@DisplayName("publishPendingEvents marks FAILED when retryCount exceeds maxRetries")
	void publishPendingEvents_maxRetriesExceeded_marksFailed() {
		BookEmbeddingOutbox outbox = new BookEmbeddingOutbox("evt-3", 42L, 3L, BookEmbeddingAction.UPDATED);
		ReflectionTestUtils.setField(outbox, "id", 12L);
		outbox.setRetryCount(3);

		when(outboxTxService.claimBatch(any(Instant.class), any(Instant.class), eq(20))).thenReturn(List.of(outbox));
		CompletableFuture<SendResult<String, BookEmbeddingEvent>> failedFuture = new CompletableFuture<>();
		failedFuture.completeExceptionally(new RuntimeException("Timeout"));
		when(bookEmbeddingKafkaTemplate.send(eq(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS), eq("42"),
				any(BookEmbeddingEvent.class)))
			.thenReturn(failedFuture);

		relay.publishPendingEvents();

		verify(outboxTxService).markFailed(eq(12L), eq(4), contains("Timeout"));
		verify(outboxTxService, never()).scheduleRetry(anyLong(), anyInt(), any(), any());
	}

}
