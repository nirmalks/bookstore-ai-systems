package com.nirmalks.catalog_service.book.dto;

import java.time.Instant;

public record CachedBookSummary(BookThemesLlmResponse response, String modelName, Instant generatedAt) {
}
