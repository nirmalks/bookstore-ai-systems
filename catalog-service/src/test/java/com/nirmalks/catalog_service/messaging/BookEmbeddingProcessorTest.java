package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.event.BookEmbeddingAction;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.book.service.BookEmbeddingService;
import com.nirmalks.catalog_service.idempotency.repository.ProcessedEventRepository;
import com.nirmalks.catalog_service.messaging.BookEmbeddingPersistenceService.PersistResult;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookEmbeddingProcessorTest {

	@Mock
	private ProcessedEventRepository processedEventRepository;

	@Mock
	private BookEmbeddingPersistenceService persistenceService;

	@Mock
	private BookEmbeddingService bookEmbeddingService;

	@Mock
	private EmbeddingModel embeddingModel;

	private SimpleMeterRegistry meterRegistry;

	private BookEmbeddingProcessor processor;

	private Book sampleBook;

	@BeforeEach
	void setUp() {
		meterRegistry = new SimpleMeterRegistry();
		BookMetrics bookMetrics = new BookMetrics(meterRegistry);
		processor = new BookEmbeddingProcessor(processedEventRepository, persistenceService, bookEmbeddingService,
				embeddingModel, bookMetrics, "nomic-embed-text");

		sampleBook = new Book();
		sampleBook.setId(10L);
		sampleBook.setTitle("Designing Data-Intensive Applications");
	}

	@Test
	@DisplayName("Skips immediately when fast-path existsByEventId returns true")
	void process_fastPathDuplicate_skipped() {
		BookEmbeddingEvent event = new BookEmbeddingEvent("evt-1", 10L, 0L, BookEmbeddingAction.CREATED, Instant.now());
		when(processedEventRepository.existsByEventId("evt-1")).thenReturn(true);

		processor.process(event);

		verifyNoInteractions(persistenceService, embeddingModel);
	}

	@Test
	@DisplayName("Skips cleanly when book was deleted before read stage")
	void process_missingBook_skippedWithoutError() {
		BookEmbeddingEvent event = new BookEmbeddingEvent("evt-2", 10L, 0L, BookEmbeddingAction.CREATED, Instant.now());
		when(processedEventRepository.existsByEventId("evt-2")).thenReturn(false);
		when(persistenceService.loadBookForEmbedding(10L)).thenReturn(Optional.empty());

		processor.process(event);

		verifyNoInteractions(embeddingModel);
		verify(persistenceService, never()).persistIfFirstAndNewer(any(), any(), anyLong(), any(), any(), any());
	}

	@Test
	@DisplayName("Generates embedding outside tx and persists atomically on happy path")
	void process_happyPath_embedsAndPersists() {
		BookEmbeddingEvent event = new BookEmbeddingEvent("evt-3", 10L, 1L, BookEmbeddingAction.UPDATED, Instant.now());
		when(processedEventRepository.existsByEventId("evt-3")).thenReturn(false);
		when(persistenceService.loadBookForEmbedding(10L)).thenReturn(Optional.of(sampleBook));
		when(bookEmbeddingService.buildChunkContent(sampleBook)).thenReturn("Title: DDIA.");
		when(embeddingModel.embed("Title: DDIA.")).thenReturn(new float[] { 0.1f, 0.2f });
		when(persistenceService.persistIfFirstAndNewer("evt-3", 10L, 1L, "Title: DDIA.", "[0.1,0.2]",
				"nomic-embed-text"))
				.thenReturn(PersistResult.PERSISTED);

		processor.process(event);

		verify(persistenceService).persistIfFirstAndNewer("evt-3", 10L, 1L, "Title: DDIA.", "[0.1,0.2]",
				"nomic-embed-text");
		assertThat(meterRegistry.counter("catalog.embedding.async.success.total", "action", "UPDATED").count())
				.isEqualTo(1.0);
	}

	@Test
	@DisplayName("Handles mid-flight FK violation when book is deleted between read and write stages")
	void process_midFlightBookDeletion_handledWithoutRetry() {
		BookEmbeddingEvent event = new BookEmbeddingEvent("evt-4", 10L, 1L, BookEmbeddingAction.UPDATED, Instant.now());
		when(processedEventRepository.existsByEventId("evt-4")).thenReturn(false);
		when(persistenceService.loadBookForEmbedding(10L)).thenReturn(Optional.of(sampleBook));
		when(bookEmbeddingService.buildChunkContent(sampleBook)).thenReturn("Title: DDIA.");
		when(embeddingModel.embed("Title: DDIA.")).thenReturn(new float[] { 0.1f });
		when(persistenceService.persistIfFirstAndNewer(any(), any(), anyLong(), any(), any(), any()))
				.thenThrow(new DataIntegrityViolationException("fk_book_embedding_book violated"));

		processor.process(event);

		assertThat(meterRegistry.find("catalog.embedding.async.failure.total").tag("action", "UPDATED").counter())
				.isNull();
	}

	@Test
	@DisplayName("Propagates Ollama failure and records async failure metric for DLT retry")
	void process_ollamaFailure_rethrowsForRetryAndDlt() {
		BookEmbeddingEvent event = new BookEmbeddingEvent("evt-5", 10L, 0L, BookEmbeddingAction.CREATED, Instant.now());
		when(processedEventRepository.existsByEventId("evt-5")).thenReturn(false);
		when(persistenceService.loadBookForEmbedding(10L)).thenReturn(Optional.of(sampleBook));
		when(bookEmbeddingService.buildChunkContent(sampleBook)).thenReturn("Title: DDIA.");
		when(embeddingModel.embed("Title: DDIA.")).thenThrow(new RuntimeException("Ollama unreachable"));

		assertThatThrownBy(() -> processor.process(event)).isInstanceOf(RuntimeException.class)
				.hasMessageContaining("Ollama unreachable");

		verify(persistenceService, never()).persistIfFirstAndNewer(any(), any(), anyLong(), any(), any(), any());
		assertThat(meterRegistry.counter("catalog.embedding.async.failure.total", "action", "CREATED").count())
				.isEqualTo(1.0);
	}

}
