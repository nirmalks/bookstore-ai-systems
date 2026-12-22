package com.nirmalks.catalog_service.book.dto;

import java.util.List;

public record BookSummaryContext(Long bookId, String title, List<String> authors, List<String> genres,
		String description) {
}
