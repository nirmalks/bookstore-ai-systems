package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.BookSummaryContext;
import com.nirmalks.catalog_service.book.dto.BookThemesLlmResponse;
import com.nirmalks.catalog_service.book.dto.BookThemesSummaryDto;
import com.nirmalks.catalog_service.book.dto.CachedBookSummary;
import com.nirmalks.catalog_service.book.dto.DifficultyLevel;
import com.nirmalks.catalog_service.book.summary.BookSummaryGenerationException.FailureReason;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.validation.Validation;

class BookSummaryServiceTest {

	private BookSummaryContextLoader contextLoader;

	private BookSummaryCache summaryCache;

	private ChatModel chatModel;

	private BookSummaryProperties properties;

	private SimpleMeterRegistry meterRegistry;

	private BookSummaryService service;

	@BeforeEach
	void setUp() {
		contextLoader = mock(BookSummaryContextLoader.class);
		summaryCache = mock(BookSummaryCache.class);
		chatModel = mock(ChatModel.class);
		properties = new BookSummaryProperties();
		meterRegistry = new SimpleMeterRegistry();

		ObjectMapper objectMapper = new ObjectMapper();
		BookSummaryCacheKeyGenerator keyGenerator = new BookSummaryCacheKeyGenerator(objectMapper);
		BookSummaryPromptBuilder promptBuilder = new BookSummaryPromptBuilder();
		BookThemesResponseParser parser = new BookThemesResponseParser(
				Validation.buildDefaultValidatorFactory().getValidator(), objectMapper);

		service = new BookSummaryService(
				contextLoader,
				keyGenerator,
				summaryCache,
				promptBuilder,
				parser,
				chatModel,
				properties,
				meterRegistry);
	}

	@Test
	void cacheHitReturnsOriginalGeneratedAtWithoutCallingChatModel() {
		Instant originalTime = Instant.parse("2026-12-10T08:00:00Z");
		BookSummaryContext context = sampleContext();
		when(contextLoader.loadContext(1L)).thenReturn(context);
		when(summaryCache.get(any()))
				.thenReturn(Optional.of(new CachedBookSummary(sampleLlmResponse(), "qwen3:4b", originalTime)));

		BookThemesSummaryDto dto = service.getBookThemesSummary(1L);

		assertThat(dto.bookId()).isEqualTo(1L);
		assertThat(dto.bookTitle()).isEqualTo("Refactoring");
		assertThat(dto.generatedAt()).isEqualTo(originalTime);
		verifyNoInteractions(chatModel);
		assertThat(meterRegistry.counter("catalog.llm.summary.request.success.total", "cache_hit", "true").count())
				.isEqualTo(1.0);
	}

	@Test
	void cacheMissCallsModelParsesValidatesCachesAndRecordsMetrics() {
		BookSummaryContext context = sampleContext();
		when(contextLoader.loadContext(1L)).thenReturn(context);
		when(summaryCache.get(any())).thenReturn(Optional.empty());
		when(chatModel.call(any(Prompt.class)))
				.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
						{
						  "summary": "A classic guide to improving existing code safely.",
						  "keyThemes": ["Code smells", "Safe refactoring"],
						  "targetAudience": "Software engineers",
						  "difficultyLevel": "INTERMEDIATE",
						  "keyTakeaways": ["Make small steps", "Run tests after every change"]
						}
						""")))));

		BookThemesSummaryDto dto = service.getBookThemesSummary(1L);

		assertThat(dto.bookId()).isEqualTo(1L);
		assertThat(dto.difficultyLevel()).isEqualTo(DifficultyLevel.INTERMEDIATE);
		assertThat(dto.modelName()).isEqualTo("qwen3:4b");
		assertThat(dto.generatedAt()).isNotNull();
		verify(summaryCache).put(any(), any());
		assertThat(meterRegistry.counter("catalog.llm.summary.generation.total").count()).isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.llm.summary.request.success.total", "cache_hit", "false").count())
				.isEqualTo(1.0);
	}

	@Test
	void returnsControlled503OnOllamaTimeout() {
		properties.setTimeoutMs(50);
		when(contextLoader.loadContext(1L)).thenReturn(sampleContext());
		when(summaryCache.get(any())).thenReturn(Optional.empty());
		when(chatModel.call(any(Prompt.class))).thenAnswer(inv -> {
			Thread.sleep(300);
			return null;
		});

		assertThatThrownBy(() -> service.getBookThemesSummary(1L))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.OLLAMA_ERROR));

		assertThat(
				meterRegistry.counter("catalog.llm.summary.generation.failure.total", "reason", "ollama_error").count())
				.isEqualTo(1.0);
		assertThat(meterRegistry.counter("catalog.llm.summary.request.failure.total").count()).isEqualTo(1.0);
	}

	private BookSummaryContext sampleContext() {
		return new BookSummaryContext(1L, "Refactoring", List.of("Martin Fowler"), List.of("Software Engineering"),
				"Improving the design of existing code.");
	}

	private BookThemesLlmResponse sampleLlmResponse() {
		return new BookThemesLlmResponse(
				"A classic guide to improving existing code safely.",
				List.of("Code smells", "Safe refactoring"),
				"Software engineers",
				DifficultyLevel.INTERMEDIATE,
				List.of("Make small steps", "Run tests after every change"));
	}
}
