package com.nirmalks.catalog_service.book.summary;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.BookSummaryContext;

/**
 * Generates deterministic, content-versioned Redis cache keys for book theme
 * summaries.
 * Every prompt-influencing field is normalized and serialized structurally so
 * field
 * boundaries cannot collide and author/genre changes invalidate stale entries.
 */
@Component
public class BookSummaryCacheKeyGenerator {

	private static final String KEY_PREFIX = "catalog:summary:v1";

	private final ObjectMapper objectMapper;

	public BookSummaryCacheKeyGenerator(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public String generateKey(BookSummaryContext context, String model, String modelRevision, String promptRevision) {
		String contentHash = computeContentHash(context);
		return String.join(":",
				KEY_PREFIX,
				String.valueOf(context.bookId()),
				contentHash,
				sanitizeSegment(model),
				sanitizeSegment(modelRevision),
				sanitizeSegment(promptRevision));
	}

	String computeContentHash(BookSummaryContext context) {
		CanonicalSummaryInput canonical = new CanonicalSummaryInput(
				normalizeText(context.title()),
				normalizeList(context.authors()),
				normalizeList(context.genres()),
				normalizeText(context.description()));
		try {
			byte[] jsonBytes = objectMapper.writeValueAsBytes(canonical);
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(jsonBytes);
			return HexFormat.of().formatHex(digest).substring(0, 16);
		} catch (JsonProcessingException | NoSuchAlgorithmException ex) {
			throw new IllegalStateException("Failed to compute deterministic summary content hash", ex);
		}
	}

	private String normalizeText(String value) {
		if (value == null) {
			return "";
		}
		return value.trim().replaceAll("\\s+", " ");
	}

	private List<String> normalizeList(List<String> values) {
		if (values == null) {
			return List.of();
		}
		return values.stream()
				.filter(Objects::nonNull)
				.map(this::normalizeText)
				.filter(s -> !s.isEmpty())
				.distinct()
				.sorted()
				.toList();
	}

	private String sanitizeSegment(String segment) {
		return segment == null ? "unknown" : segment.trim().replace(":", "_");
	}

	private record CanonicalSummaryInput(String title, List<String> authors, List<String> genres, String description) {
	}
}
