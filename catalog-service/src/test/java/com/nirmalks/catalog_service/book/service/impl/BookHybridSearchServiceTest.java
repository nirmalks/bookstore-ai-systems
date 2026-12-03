package com.nirmalks.catalog_service.book.service.impl;

import com.nirmalks.catalog_service.book.config.HybridSearchProperties;
import com.nirmalks.catalog_service.book.dto.BookDto;
import com.nirmalks.catalog_service.book.dto.SearchMode;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.service.BookServiceImpl;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import exceptions.ServiceUnavailableException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookHybridSearchServiceTest {

	@Mock
	private BookRepository bookRepository;

	@Mock
	private EmbeddingModel embeddingModel;

	@Spy
	private HybridSearchProperties hybridSearchProperties = new HybridSearchProperties();

	@Spy
	private BookMetrics bookMetrics = new BookMetrics(new SimpleMeterRegistry());

	@InjectMocks
	private BookServiceImpl bookService;

	private Book sampleBook;

	@BeforeEach
	void setUp() {
		sampleBook = new Book();
		sampleBook.setId(19L);
		sampleBook.setTitle("Refactoring");
		sampleBook.setPrice(47.5);
		sampleBook.setStock(95);
		sampleBook.setIsbn("978-0-01-000019-9");
		sampleBook.setPublishedDate(LocalDate.of(2023, 1, 1));
		sampleBook.setAuthors(List.of());
		sampleBook.setGenres(List.of());
	}

	@Test
	@DisplayName("Blank search routes to BookSpecification without calling EmbeddingModel")
	@SuppressWarnings("unchecked")
	void blankSearch_routesToSpecification_noEmbedding() {
		when(bookRepository.findAll(any(Specification.class), any(Pageable.class)))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> result = bookService.getFilteredBooks("   ", "Software Engineering", null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);

		assertThat(result.getContent()).hasSize(1);
		verifyNoInteractions(embeddingModel);
		verify(bookRepository).findAll(any(Specification.class), eq(PageRequest.of(0, 10)));
	}

	@Test
	@DisplayName("HYBRID mode embeds query and delegates to searchBooksHybridRrf")
	void hybridMode_embedsAndCallsHybridRrf() {
		when(embeddingModel.embed("thoughtworks guy")).thenReturn(new float[] { 0.1f, 0.2f });
		when(bookRepository.searchBooksHybridRrf(eq("thoughtworks guy"), eq("[0.1,0.2]"), eq("nomic-embed-text"),
				eq(0.35), eq(100), eq(60), eq(1.0), eq(1.0), eq("Software Engineering"), isNull(), isNull(), isNull(),
				eq(60.0), eq(PageRequest.of(0, 10))))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> result = bookService.getFilteredBooks("  thoughtworks guy  ", "Software Engineering", null, null,
				null, 60.0, "title", "asc", 0, 10, SearchMode.HYBRID);

		assertThat(result.getContent()).hasSize(1);
		assertThat(result.getContent().get(0).title()).isEqualTo("Refactoring");
		verify(bookMetrics).stopHybridSearchTimer(any(), eq(SearchMode.HYBRID), eq(false));
	}

	@Test
	@DisplayName("FTS mode skips EmbeddingModel and delegates to searchBooksFullText")
	void ftsMode_skipsEmbeddingAndCallsFullText() {
		when(bookRepository.searchBooksFullText("refactoring", null, null, null, null, null, PageRequest.of(0, 10)))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> result = bookService.getFilteredBooks("refactoring", null, null, null, null, null, "title", "asc",
				0, 10, SearchMode.FTS);

		assertThat(result.getContent()).hasSize(1);
		verifyNoInteractions(embeddingModel);
		verify(bookRepository).searchBooksFullText("refactoring", null, null, null, null, null, PageRequest.of(0, 10));
	}

	@Test
	@DisplayName("SEMANTIC mode calls searchBooksSemantic and throws ServiceUnavailableException on embedding failure")
	void semanticMode_vectorOnly_andFailsClosedOnOllamaError() {
		when(embeddingModel.embed("code smells")).thenReturn(new float[] { 0.5f, 0.6f });
		when(bookRepository.searchBooksSemantic("[0.5,0.6]", "nomic-embed-text", 0.35, null, null, null, null, null,
				PageRequest.of(0, 5)))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> ok = bookService.getFilteredBooks("code smells", null, null, null, null, null, "title", "asc", 0,
				5, SearchMode.SEMANTIC);
		assertThat(ok.getContent()).hasSize(1);

		when(embeddingModel.embed("down")).thenThrow(new RuntimeException("Connection refused"));
		assertThatThrownBy(() -> bookService.getFilteredBooks("down", null, null, null, null, null, "title", "asc", 0,
				5, SearchMode.SEMANTIC))
			.isInstanceOf(ServiceUnavailableException.class);
		verify(bookRepository, never()).searchBooksFullText(any(), any(), any(), any(), any(), any(), any());
	}

	@Test
	@DisplayName("HYBRID falls back to FTS when EmbeddingModel fails, but propagates DB exceptions")
	void hybridMode_fallsBackOnEmbeddingFailure_propagatesDbFailure() {
		when(embeddingModel.embed("refactoring")).thenThrow(new RuntimeException("Ollama timeout"));
		when(bookRepository.searchBooksFullText("refactoring", null, null, null, null, null, PageRequest.of(0, 10)))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> fallbackResult = bookService.getFilteredBooks("refactoring", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);
		assertThat(fallbackResult.getContent()).hasSize(1);
		verify(bookMetrics).incrementHybridSearchFallback(SearchMode.HYBRID);
		verify(bookMetrics).stopHybridSearchTimer(any(), eq(SearchMode.HYBRID), eq(true));

		when(embeddingModel.embed("db error")).thenReturn(new float[] { 0.1f });
		when(bookRepository.searchBooksHybridRrf(eq("db error"), anyString(), anyString(), anyDouble(), anyInt(), anyInt(),
				anyDouble(), anyDouble(), any(), any(), any(), any(), any(), any()))
			.thenThrow(new DataAccessResourceFailureException("DB down"));

		assertThatThrownBy(() -> bookService.getFilteredBooks("db error", null, null, null, null, null, "title", "asc",
				0, 10, SearchMode.HYBRID))
			.isInstanceOf(DataAccessResourceFailureException.class);
	}

	@Test
	@DisplayName("search.hybrid.enabled=false routes HYBRID requests to FTS")
	void hybridDisabled_routesHybridToFts() {
		hybridSearchProperties.setEnabled(false);
		when(bookRepository.searchBooksFullText("clean code", null, null, null, null, null, PageRequest.of(0, 10)))
			.thenReturn(new PageImpl<>(List.of(sampleBook)));

		Page<BookDto> result = bookService.getFilteredBooks("clean code", null, null, null, null, null, "title", "asc",
				0, 10, SearchMode.HYBRID);

		assertThat(result.getContent()).hasSize(1);
		verifyNoInteractions(embeddingModel);
	}

	@Test
	@DisplayName("Invalid query length or filter ranges throw IllegalArgumentException")
	void invalidInputs_throwIllegalArgumentException() {
		assertThatThrownBy(() -> bookService.getFilteredBooks("a".repeat(256), null, null, null, null, null, "title",
				"asc", 0, 10, SearchMode.HYBRID))
			.isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(() -> bookService.getFilteredBooks("test", null, null, null, 100.0, 50.0, "title", "asc", 0,
				10, SearchMode.HYBRID))
			.isInstanceOf(IllegalArgumentException.class);

		assertThatThrownBy(() -> bookService.getFilteredBooks("test", null, LocalDate.of(2025, 1, 2),
				LocalDate.of(2025, 1, 1), null, null, "title", "asc", 0, 10, SearchMode.HYBRID))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
