package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.dto.BookThemesLlmResponse;
import com.nirmalks.catalog_service.book.dto.DifficultyLevel;
import com.nirmalks.catalog_service.book.summary.BookSummaryGenerationException.FailureReason;

import exceptions.ServiceUnavailableException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;

class BookThemesResponseParserTest {

	private BookThemesResponseParser parser;

	@BeforeEach
	void setUp() {
		ValidatorFactory factory = Validation.buildDefaultValidatorFactory();
		Validator validator = factory.getValidator();
		parser = new BookThemesResponseParser(validator, new ObjectMapper());
	}

	@Test
	void parsesAndValidatesValidResponse() {
		String validJson = """
				{
				  "summary": "A practical guide to writing clean, maintainable object-oriented software.",
				  "keyThemes": ["Code readability", "Refactoring", "Unit testing"],
				  "targetAudience": "Intermediate Java and OOP developers",
				  "difficultyLevel": "INTERMEDIATE",
				  "keyTakeaways": ["Keep functions small and focused", "Write expressive tests first"]
				}
				""";

		BookThemesLlmResponse result = parser.parseAndValidate(validJson);

		assertThat(result.summary()).contains("clean, maintainable");
		assertThat(result.keyThemes()).containsExactly("Code readability", "Refactoring", "Unit testing");
		assertThat(result.targetAudience()).isEqualTo("Intermediate Java and OOP developers");
		assertThat(result.difficultyLevel()).isEqualTo(DifficultyLevel.INTERMEDIATE);
		assertThat(result.keyTakeaways()).hasSize(2);
	}

	@Test
	void rejectsNullAndBlankResponses() {
		assertThatThrownBy(() -> parser.parseAndValidate(null))
				.isInstanceOf(ServiceUnavailableException.class)
				.isInstanceOfSatisfying(BookSummaryGenerationException.class,
						ex -> assertThat(ex.getReason()).isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));

		assertThatThrownBy(() -> parser.parseAndValidate("   \n\t "))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));
	}

	@Test
	void rejectsMalformedAndTruncatedJsonWithoutLeakingRawOutput() {
		String malformed = "Sure! Here is the summary: not json";
		String truncated = """
				{"summary": "A great book", "keyThemes": ["Architecture"
				""";

		assertThatThrownBy(() -> parser.parseAndValidate(malformed))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> {
					assertThat(((BookSummaryGenerationException) ex).getReason())
							.isEqualTo(FailureReason.OUTPUT_PARSE_FAILED);
					assertThat(ex.getMessage()).doesNotContain(malformed);
				});

		assertThatThrownBy(() -> parser.parseAndValidate(truncated))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));
	}

	@Test
	void rejectsUnexpectedJsonProperty() {
		String extraFieldJson = """
				{
				  "summary": "A practical guide.",
				  "keyThemes": ["Design", "Testing"],
				  "targetAudience": "Developers",
				  "difficultyLevel": "BEGINNER",
				  "keyTakeaways": ["Practice daily", "Review code"],
				  "extraField": "unexpected"
				}
				""";

		assertThatThrownBy(() -> parser.parseAndValidate(extraFieldJson))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));
	}

	@Test
	void rejectsInvalidEnumValue() {
		String invalidEnumJson = """
				{
				  "summary": "A practical guide.",
				  "keyThemes": ["Design", "Testing"],
				  "targetAudience": "Developers",
				  "difficultyLevel": "EXPERT",
				  "keyTakeaways": ["Practice daily", "Review code"]
				}
				""";

		assertThatThrownBy(() -> parser.parseAndValidate(invalidEnumJson))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));
	}

	@Test
	void rejectsMissingRequiredPropertyAndJakartaConstraintViolations() {
		String missingRequiredField = """
				{
				  "summary": "A practical guide.",
				  "keyThemes": ["Design", "Testing"],
				  "targetAudience": "Developers",
				  "keyTakeaways": ["Practice daily", "Review code"]
				}
				""";

		assertThatThrownBy(() -> parser.parseAndValidate(missingRequiredField))
				.isInstanceOf(ServiceUnavailableException.class)
				.isInstanceOfSatisfying(BookSummaryGenerationException.class,
						ex -> assertThat(ex.getReason()).isEqualTo(FailureReason.OUTPUT_PARSE_FAILED));

		String tooFewThemesAndBlankSummary = """
				{
				  "summary": "   ",
				  "keyThemes": ["Only one theme"],
				  "targetAudience": "Developers",
				  "difficultyLevel": "ADVANCED",
				  "keyTakeaways": %s
				}
				""".formatted("[\"One\", \"Two\"]");

		assertThatThrownBy(() -> parser.parseAndValidate(tooFewThemesAndBlankSummary))
				.isInstanceOf(BookSummaryGenerationException.class)
				.satisfies(ex -> assertThat(((BookSummaryGenerationException) ex).getReason())
						.isEqualTo(FailureReason.BEAN_VALIDATION_FAILED));
	}

	@Test
	void exposesNonEmptyJsonSchemaMap() {
		assertThat(parser.getJsonSchemaMap()).containsKeys("type", "properties", "required");
		assertThat((List<?>) parser.getJsonSchemaMap().get("required")).hasSize(5);
	}
}
