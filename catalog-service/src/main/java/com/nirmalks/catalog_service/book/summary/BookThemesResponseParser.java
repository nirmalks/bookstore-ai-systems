package com.nirmalks.catalog_service.book.summary;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.BookThemesLlmResponse;
import com.nirmalks.catalog_service.book.summary.BookSummaryGenerationException.FailureReason;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;

/**
 * Parses and validates raw LLM structured output into
 * {@link BookThemesLlmResponse}.
 * Provider-side JSON Schema is best-effort; this component enforces strict
 * deserialization
 * and Jakarta Bean Validation as the authoritative contract boundary.
 */
@Component
public class BookThemesResponseParser {

	private static final Logger log = LoggerFactory.getLogger(BookThemesResponseParser.class);

	private final BeanOutputConverter<BookThemesLlmResponse> outputConverter;

	private final Validator validator;

	public BookThemesResponseParser(Validator validator, ObjectMapper objectMapper) {
		ObjectMapper strictMapper = objectMapper.copy()
				.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
		this.outputConverter = new BeanOutputConverter<>(BookThemesLlmResponse.class, strictMapper);
		this.validator = validator;
	}

	public Map<String, Object> getJsonSchemaMap() {
		return outputConverter.getJsonSchemaMap();
	}

	public BookThemesLlmResponse parseAndValidate(String rawContent) {
		if (rawContent == null || rawContent.isBlank()) {
			log.warn("LLM returned empty or blank book summary response");
			throw new BookSummaryGenerationException(FailureReason.OUTPUT_PARSE_FAILED);
		}

		final BookThemesLlmResponse parsed;
		try {
			parsed = outputConverter.convert(rawContent);
		} catch (RuntimeException ex) {
			log.warn("Failed to parse LLM book summary JSON response: {}", ex.getClass().getSimpleName());
			throw new BookSummaryGenerationException(FailureReason.OUTPUT_PARSE_FAILED, ex);
		}

		if (parsed == null) {
			log.warn("BeanOutputConverter returned null for book summary response");
			throw new BookSummaryGenerationException(FailureReason.OUTPUT_PARSE_FAILED);
		}

		Set<ConstraintViolation<BookThemesLlmResponse>> violations = validator.validate(parsed);
		if (!violations.isEmpty()) {
			String violationPaths = violations.stream()
					.map(v -> v.getPropertyPath().toString())
					.sorted()
					.collect(Collectors.joining(", "));
			log.warn("LLM book summary failed Bean Validation on fields: [{}]", violationPaths);
			throw new BookSummaryGenerationException(FailureReason.BEAN_VALIDATION_FAILED);
		}

		return parsed;
	}
}
