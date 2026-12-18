package com.nirmalks.catalog_service.book.dto;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonProperty;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record BookThemesLlmResponse(
		@JsonProperty(required = true) @NotBlank @Size(max = 600) String summary,
		@JsonProperty(required = true) @NotEmpty @Size(min = 2, max = 5) List<@NotBlank @Size(max = 80) String> keyThemes,
		@JsonProperty(required = true) @NotBlank @Size(max = 200) String targetAudience,
		@JsonProperty(required = true) @NotNull DifficultyLevel difficultyLevel,
		@JsonProperty(required = true) @NotEmpty @Size(min = 2, max = 4) List<@NotBlank @Size(max = 200) String> keyTakeaways) {
}
