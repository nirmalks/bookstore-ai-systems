package com.nirmalks.catalog_service.book.summary;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.stereotype.Service;

import com.nirmalks.catalog_service.book.dto.BookSummaryContext;
import com.nirmalks.catalog_service.book.dto.BookThemesLlmResponse;
import com.nirmalks.catalog_service.book.dto.BookThemesSummaryDto;
import com.nirmalks.catalog_service.book.dto.CachedBookSummary;
import com.nirmalks.catalog_service.book.summary.BookSummaryGenerationException.FailureReason;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;

/**
 * Orchestrates book theme summarization:
 * 1. Short read-only DB context load ({@link BookSummaryContextLoader})
 * 2. Fail-open Redis cache lookup ({@link BookSummaryCache})
 * 3. Bounded-timeout Ollama inference with JSON Schema format
 * ({@link ChatModel})
 * 4. Authoritative server-side parse & Bean Validation
 * ({@link BookThemesResponseParser})
 * 5. Fail-open Redis write & public DTO assembly
 */
@Service
public class BookSummaryService {

	private static final Logger log = LoggerFactory.getLogger(BookSummaryService.class);

	private final BookSummaryContextLoader contextLoader;

	private final BookSummaryCacheKeyGenerator keyGenerator;

	private final BookSummaryCache summaryCache;

	private final BookSummaryPromptBuilder promptBuilder;

	private final BookThemesResponseParser responseParser;

	private final ChatModel chatModel;

	private final BookSummaryProperties properties;

	private final MeterRegistry meterRegistry;

	public BookSummaryService(BookSummaryContextLoader contextLoader, BookSummaryCacheKeyGenerator keyGenerator,
			BookSummaryCache summaryCache, BookSummaryPromptBuilder promptBuilder,
			BookThemesResponseParser responseParser, ChatModel chatModel, BookSummaryProperties properties,
			MeterRegistry meterRegistry) {
		this.contextLoader = contextLoader;
		this.keyGenerator = keyGenerator;
		this.summaryCache = summaryCache;
		this.promptBuilder = promptBuilder;
		this.responseParser = responseParser;
		this.chatModel = chatModel;
		this.properties = properties;
		this.meterRegistry = meterRegistry;
	}

	public BookThemesSummaryDto getBookThemesSummary(Long bookId) {
		Timer.Sample totalSample = Timer.start(meterRegistry);
		BookSummaryContext context = contextLoader.loadContext(bookId);

		String cacheKey = keyGenerator.generateKey(
				context,
				properties.getModel(),
				properties.getModelRevision(),
				properties.getPromptRevision());

		Optional<CachedBookSummary> cached = summaryCache.get(cacheKey);
		if (cached.isPresent()) {
			totalSample.stop(Timer.builder("catalog.llm.summary.duration").tag("cache_hit", "true")
					.register(meterRegistry));
			meterRegistry.counter("catalog.llm.summary.request.success.total", "cache_hit", "true").increment();
			return assembleDto(context, cached.get());
		}

		meterRegistry.counter("catalog.llm.summary.generation.total").increment();
		Timer.Sample genSample = Timer.start(meterRegistry);
		try {
			String rawContent = callModelWithTimeout(context);
			BookThemesLlmResponse parsed = responseParser.parseAndValidate(rawContent);
			genSample.stop(meterRegistry.timer("catalog.llm.summary.generation.duration"));

			CachedBookSummary entry = new CachedBookSummary(parsed, properties.getModel(), Instant.now());
			summaryCache.put(cacheKey, entry);

			totalSample.stop(Timer.builder("catalog.llm.summary.duration").tag("cache_hit", "false")
					.register(meterRegistry));
			meterRegistry.counter("catalog.llm.summary.request.success.total", "cache_hit", "false").increment();
			return assembleDto(context, entry);
		} catch (BookSummaryGenerationException ex) {
			genSample.stop(meterRegistry.timer("catalog.llm.summary.generation.duration"));
			totalSample.stop(Timer.builder("catalog.llm.summary.duration").tag("cache_hit", "false")
					.register(meterRegistry));
			meterRegistry.counter("catalog.llm.summary.generation.failure.total",
					"reason", ex.getReason().tagValue()).increment();
			meterRegistry.counter("catalog.llm.summary.request.failure.total").increment();
			throw ex;
		}
	}

	private String callModelWithTimeout(BookSummaryContext context) {
		OllamaOptions options = OllamaOptions.builder()
				.model(properties.getModel())
				.format(responseParser.getJsonSchemaMap())
				.temperature(properties.getTemperature())
				.build();

		Prompt prompt = new Prompt(
				List.of(
						new SystemMessage(promptBuilder.systemPrompt()),
						new UserMessage(promptBuilder.userPrompt(context))),
				options);

		CompletableFuture<ChatResponse> future = CompletableFuture.supplyAsync(() -> chatModel.call(prompt));
		try {
			ChatResponse response = future.get(properties.getTimeoutMs(), TimeUnit.MILLISECONDS);
			if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
				return null;
			}
			return response.getResult().getOutput().getText();
		} catch (TimeoutException ex) {
			future.cancel(true);
			log.warn("Ollama book summary timed out after {} ms for bookId={}", properties.getTimeoutMs(),
					context.bookId());
			throw new BookSummaryGenerationException(FailureReason.OLLAMA_ERROR, ex);
		} catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			future.cancel(true);
			log.warn("Interrupted while waiting for Ollama book summary for bookId={}", context.bookId());
			throw new BookSummaryGenerationException(FailureReason.OLLAMA_ERROR, ex);
		} catch (ExecutionException | RuntimeException ex) {
			Throwable cause = ex instanceof ExecutionException && ex.getCause() != null ? ex.getCause() : ex;
			log.warn("Ollama book summary call failed for bookId={}: {}", context.bookId(),
					cause.getClass().getSimpleName());
			throw new BookSummaryGenerationException(FailureReason.OLLAMA_ERROR, cause);
		}
	}

	private BookThemesSummaryDto assembleDto(BookSummaryContext context, CachedBookSummary cached) {
		BookThemesLlmResponse llm = cached.response();
		return new BookThemesSummaryDto(
				context.bookId(),
				context.title(),
				llm.summary(),
				llm.keyThemes(),
				llm.targetAudience(),
				llm.difficultyLevel(),
				llm.keyTakeaways(),
				cached.modelName(),
				cached.generatedAt());
	}
}
