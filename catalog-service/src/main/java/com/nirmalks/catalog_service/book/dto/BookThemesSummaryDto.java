package com.nirmalks.catalog_service.book.dto;

import java.time.Instant;
import java.util.List;

public record BookThemesSummaryDto(Long bookId, String bookTitle, String summary, List<String> keyThemes,
		String targetAudience, DifficultyLevel difficultyLevel, List<String> keyTakeaways, String modelName,
		Instant generatedAt) {
}
