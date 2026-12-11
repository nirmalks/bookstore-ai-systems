package com.nirmalks.catalog_service.book.search;

import org.springframework.stereotype.Component;

import java.util.Locale;

/**
 * Canonicalizes user search queries so equivalent inputs share both the same
 * Redis cache
 * key and the same canonical embedding model input.
 */
@Component
public class QueryNormalizer {

	public String normalize(String query) {
		if (query == null || query.isBlank()) {
			return "";
		}
		return query.trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
	}

}
