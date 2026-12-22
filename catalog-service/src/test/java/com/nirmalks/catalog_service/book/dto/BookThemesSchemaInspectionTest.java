package com.nirmalks.catalog_service.book.dto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.ollama.api.OllamaOptions;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

class BookThemesSchemaInspectionTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	void generatedJsonSchemaMarksAllFieldsRequiredAndDefinesTypes() throws Exception {
		BeanOutputConverter<BookThemesLlmResponse> converter = new BeanOutputConverter<>(BookThemesLlmResponse.class);

		String jsonSchema = converter.getJsonSchema();
		Map<String, Object> schemaMap = converter.getJsonSchemaMap();

		assertThat(jsonSchema).isNotBlank();
		assertThat(schemaMap).isNotEmpty();

		JsonNode root = objectMapper.readTree(jsonSchema);
		assertThat(root.path("type").asText()).isEqualTo("object");

		JsonNode requiredNode = root.path("required");
		assertThat(requiredNode.isArray()).isTrue();
		assertThat(requiredNode).extracting(JsonNode::asText)
				.containsExactlyInAnyOrder("summary", "keyThemes", "targetAudience", "difficultyLevel", "keyTakeaways");

		JsonNode properties = root.path("properties");
		assertThat(properties.path("summary").path("type").asText()).isEqualTo("string");
		assertThat(properties.path("targetAudience").path("type").asText()).isEqualTo("string");

		assertThat(properties.path("keyThemes").path("type").asText()).isEqualTo("array");
		assertThat(properties.path("keyThemes").path("items").path("type").asText()).isEqualTo("string");

		assertThat(properties.path("keyTakeaways").path("type").asText()).isEqualTo("array");
		assertThat(properties.path("keyTakeaways").path("items").path("type").asText()).isEqualTo("string");

		JsonNode difficultyNode = properties.path("difficultyLevel");
		assertThat(difficultyNode.path("type").asText()).isEqualTo("string");
		assertThat(difficultyNode.path("enum")).extracting(JsonNode::asText)
				.containsExactlyInAnyOrder("BEGINNER", "INTERMEDIATE", "ADVANCED");
	}

	@Test
	void ollamaOptionsBuilderAcceptsJsonSchemaMapInFormat() {
		BeanOutputConverter<BookThemesLlmResponse> converter = new BeanOutputConverter<>(BookThemesLlmResponse.class);

		OllamaOptions options = OllamaOptions.builder()
				.model("qwen3:4b")
				.format(converter.getJsonSchemaMap())
				.temperature(0.2)
				.build();

		assertThat(options.getModel()).isEqualTo("qwen3:4b");
		assertThat(options.getTemperature()).isEqualTo(0.2);
		assertThat(options.getFormat()).isEqualTo(converter.getJsonSchemaMap());
	}

	@Test
	void strictObjectMapperRejectsUnknownJsonProperties() {
		ObjectMapper strictMapper = new ObjectMapper()
				.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
		BeanOutputConverter<BookThemesLlmResponse> strictConverter = new BeanOutputConverter<>(
				BookThemesLlmResponse.class, strictMapper);

		String jsonWithUnknownField = """
				{
				  "summary": "A concise guide to writing maintainable code.",
				  "keyThemes": ["Clean naming", "Small functions"],
				  "targetAudience": "Software engineers",
				  "difficultyLevel": "INTERMEDIATE",
				  "keyTakeaways": ["Refactor continuously", "Keep tests fast"],
				  "unexpectedExtra": "should-fail"
				}
				""";

		assertThatThrownBy(() -> strictConverter.convert(jsonWithUnknownField))
				.isInstanceOf(RuntimeException.class);

		String validJson = """
				{
				  "summary": "A concise guide to writing maintainable code.",
				  "keyThemes": ["Clean naming", "Small functions"],
				  "targetAudience": "Software engineers",
				  "difficultyLevel": "INTERMEDIATE",
				  "keyTakeaways": ["Refactor continuously", "Keep tests fast"]
				}
				""";

		BookThemesLlmResponse parsed = strictConverter.convert(validJson);
		assertThat(parsed.summary()).isEqualTo("A concise guide to writing maintainable code.");
		assertThat(parsed.keyThemes()).isEqualTo(List.of("Clean naming", "Small functions"));
		assertThat(parsed.difficultyLevel()).isEqualTo(DifficultyLevel.INTERMEDIATE);
	}
}
