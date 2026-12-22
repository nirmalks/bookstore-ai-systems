package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.ollama.api.OllamaOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.author.repository.AuthorRepository;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.genre.entity.Genre;
import com.nirmalks.catalog_service.genre.repository.GenreRepository;

/**
 * End-to-end application integration test with real BeanOutputConverter,
 * Jakarta Validator, PostgreSQL, Redis, and mocked ChatModel.
 * Note: Proves app-level schema attachment, validation, caching, and HTTP
 * contracts;
 * live Ollama grammar enforcement is verified separately via manual smoke test.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
@TestPropertySource(properties = {
		"spring.flyway.enabled=true",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"kafka.consumer.enabled=false",
		"embedding.outbox.enabled=false",
		"spring.data.redis.connect-timeout=500ms",
		"spring.data.redis.timeout=500ms",
		"redisson.retry-attempts=1",
		"redisson.retry-interval-ms=200"
})
@DirtiesContext
class BookThemesSummaryIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg15");

	@Container
	static GenericContainer<?> redis = new GenericContainer<>("redis:7-alpine").withExposedPorts(6379);

	@DynamicPropertySource
	static void redisProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.data.redis.host", redis::getHost);
		registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
	}

	@MockitoBean
	private ChatModel chatModel;

	@Autowired
	private MockMvc mockMvc;

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private AuthorRepository authorRepository;

	@Autowired
	private GenreRepository genreRepository;

	@Autowired
	private StringRedisTemplate redisTemplate;

	@Autowired
	private ObjectMapper objectMapper;

	private Book savedBook;

	@BeforeEach
	void setUp() {
		reset(chatModel);
		Set<String> keys = redisTemplate.keys("catalog:summary:*");
		if (keys != null && !keys.isEmpty()) {
			redisTemplate.delete(keys);
		}
		bookRepository.deleteAll();
		authorRepository.deleteAll();
		genreRepository.deleteAll();

		Author author = new Author();
		author.setName("Martin Fowler");
		author.setBio("Chief Scientist at Thoughtworks");
		author = authorRepository.save(author);

		Genre genre = new Genre();
		genre.setName("Software Engineering");
		genre = genreRepository.save(genre);

		Book book = new Book();
		book.setTitle("Refactoring");
		book.setIsbn("978-0134757599");
		book.setPrice(49.99);
		book.setStock(10);
		book.setPublishedDate(LocalDate.of(2018, 11, 20));
		book.setDescription("Improving the design of existing code through disciplined small transformations.");
		book.setAuthors(List.of(author));
		book.setGenres(List.of(genre));
		savedBook = bookRepository.save(book);
	}

	@Test
	void generatesCachesAndPreservesGeneratedAtAcrossRequests() throws Exception {
		when(chatModel.call(any(Prompt.class)))
				.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
						{
						  "summary": "A systematic catalog of refactorings to improve code maintainability.",
						  "keyThemes": ["Code smells", "Incremental design", "Test safety net"],
						  "targetAudience": "Practicing software developers",
						  "difficultyLevel": "INTERMEDIATE",
						  "keyTakeaways": ["Refactor in small verified steps", "Use tests before changing structure"]
						}
						""")))));

		MvcResult firstResult = mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.bookId").value(savedBook.getId()))
				.andExpect(jsonPath("$.bookTitle").value("Refactoring"))
				.andExpect(jsonPath("$.difficultyLevel").value("INTERMEDIATE"))
				.andExpect(jsonPath("$.modelName").value("qwen3:4b"))
				.andExpect(jsonPath("$.generatedAt").isNotEmpty())
				.andReturn();

		JsonNode firstJson = objectMapper.readTree(firstResult.getResponse().getContentAsString());
		String firstGeneratedAt = firstJson.path("generatedAt").asText();

		ArgumentCaptor<Prompt> promptCaptor = ArgumentCaptor.forClass(Prompt.class);
		verify(chatModel, times(1)).call(promptCaptor.capture());
		OllamaOptions sentOptions = (OllamaOptions) promptCaptor.getValue().getOptions();
		assertThat(sentOptions.getFormat()).isInstanceOf(java.util.Map.class);

		// Second call should hit Redis, preserve generatedAt, and NOT invoke ChatModel
		// again
		MvcResult secondResult = mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.generatedAt").value(firstGeneratedAt))
				.andReturn();

		assertThat(secondResult.getResponse().getContentAsString())
				.isEqualTo(firstResult.getResponse().getContentAsString());
		verify(chatModel, times(1)).call(any(Prompt.class));
	}

	@Test
	void failsOpenWhenRedisEntryIsCorruptedAndInvalidatesWhenGenreChanges() throws Exception {
		when(chatModel.call(any(Prompt.class)))
				.thenReturn(new ChatResponse(List.of(new Generation(new AssistantMessage("""
						{
						  "summary": "A systematic catalog of refactorings.",
						  "keyThemes": ["Code smells", "Incremental design"],
						  "targetAudience": "Software developers",
						  "difficultyLevel": "INTERMEDIATE",
						  "keyTakeaways": ["Refactor in small steps", "Keep tests green"]
						}
						""")))));

		mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isOk());

		Set<String> keys = redisTemplate.keys("catalog:summary:*");
		assertThat(keys).hasSize(1);
		String originalKey = keys.iterator().next();

		// Corrupt cached payload -> must fail open, regenerate, and return 200
		redisTemplate.opsForValue().set(originalKey, "{corrupted-json");
		mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isOk());
		verify(chatModel, times(2)).call(any(Prompt.class));

		// Update genre -> key must change and trigger fresh generation
		Genre newGenre = new Genre();
		newGenre.setName("Software Architecture");
		newGenre = genreRepository.save(newGenre);
		savedBook.setGenres(List.of(newGenre));
		bookRepository.save(savedBook);

		mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isOk());
		verify(chatModel, times(3)).call(any(Prompt.class));
		assertThat(redisTemplate.keys("catalog:summary:*")).hasSize(2);
	}

	@Test
	void returns503OnInvalidLlmOutputAnd404ForMissingBook() throws Exception {
		when(chatModel.call(any(Prompt.class))).thenReturn(new ChatResponse(List.of(new Generation(
				new AssistantMessage("Here is my unformatted refusal text.")))));

		mockMvc.perform(get("/api/v1/books/{id}/summary", savedBook.getId()))
				.andExpect(status().isServiceUnavailable());

		mockMvc.perform(get("/api/v1/books/{id}/summary", 999999L))
				.andExpect(status().isNotFound());

		mockMvc.perform(get("/api/v1/books/{id}/summary", 0L))
				.andExpect(status().isBadRequest());
	}
}
