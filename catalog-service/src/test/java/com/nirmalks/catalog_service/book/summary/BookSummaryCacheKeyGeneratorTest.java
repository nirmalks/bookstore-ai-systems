package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.BookSummaryContext;

class BookSummaryCacheKeyGeneratorTest {

	private final BookSummaryCacheKeyGenerator keyGenerator = new BookSummaryCacheKeyGenerator(new ObjectMapper());

	@Test
	void generatesIdenticalKeyForNormalizedWhitespaceAndUnsortedLists() {
		BookSummaryContext contextA = new BookSummaryContext(
				10L,
				"  Designing   Data-Intensive Applications ",
				List.of("Martin Kleppmann", "Alice"),
				List.of("Distributed Systems", "Databases"),
				"  Big ideas behind   reliable systems.  ");

		BookSummaryContext contextB = new BookSummaryContext(
				10L,
				"Designing Data-Intensive Applications",
				List.of("Alice", "Martin Kleppmann"),
				List.of("Databases", "Distributed Systems"),
				"Big ideas behind reliable systems.");

		String keyA = keyGenerator.generateKey(contextA, "qwen3:4b", "v1", "v1");
		String keyB = keyGenerator.generateKey(contextB, "qwen3:4b", "v1", "v1");

		assertThat(keyA).isEqualTo(keyB);
		assertThat(keyA).startsWith("catalog:summary:v1:10:");
	}

	@Test
	void changesKeyWhenAuthorGenreOrPromptRevisionChanges() {
		BookSummaryContext base = new BookSummaryContext(
				10L, "Refactoring", List.of("Martin Fowler"), List.of("Software Engineering"), "Code design.");
		BookSummaryContext authorChanged = new BookSummaryContext(
				10L, "Refactoring", List.of("Martin Fowler", "Kent Beck"), List.of("Software Engineering"),
				"Code design.");
		BookSummaryContext genreChanged = new BookSummaryContext(
				10L, "Refactoring", List.of("Martin Fowler"), List.of("Architecture"), "Code design.");

		String baseKey = keyGenerator.generateKey(base, "qwen3:4b", "v1", "v1");
		String authorKey = keyGenerator.generateKey(authorChanged, "qwen3:4b", "v1", "v1");
		String genreKey = keyGenerator.generateKey(genreChanged, "qwen3:4b", "v1", "v1");
		String promptRevKey = keyGenerator.generateKey(base, "qwen3:4b", "v1", "v2");
		String modelRevKey = keyGenerator.generateKey(base, "qwen3:4b", "v2", "v1");

		assertThat(authorKey).isNotEqualTo(baseKey);
		assertThat(genreKey).isNotEqualTo(baseKey);
		assertThat(promptRevKey).isNotEqualTo(baseKey);
		assertThat(modelRevKey).isNotEqualTo(baseKey);
	}
}
