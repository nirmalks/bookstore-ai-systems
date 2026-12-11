package com.nirmalks.catalog_service.book.search;

import com.nirmalks.catalog_service.book.dto.BookDto;
import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.dto.SearchMode;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.service.BookEmbeddingService;
import com.nirmalks.catalog_service.book.service.BookService;
import com.nirmalks.catalog_service.genre.entity.Genre;
import com.nirmalks.catalog_service.genre.repository.GenreRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest
@Testcontainers
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestPropertySource(properties = {
		"spring.flyway.enabled=true",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
		"spring.jpa.properties.hibernate.generate_statistics=true",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"kafka.consumer.enabled=false",
		"embedding.outbox.enabled=false",
		"spring.data.redis.connect-timeout=500ms",
		"spring.data.redis.timeout=500ms",
		"redisson.retry-attempts=1",
		"redisson.retry-interval-ms=200"
})
@DirtiesContext
class RedisEmbeddingCacheIT {

	private static final String MODEL_NAME = "nomic-embed-text";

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
	private EmbeddingModel embeddingModel;

	@Autowired
	private BookService bookService;

	@Autowired
	private BookEmbeddingService bookEmbeddingService;

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private BookEmbeddingRepository bookEmbeddingRepository;

	@Autowired
	private GenreRepository genreRepository;

	@Autowired
	private StringRedisTemplate stringRedisTemplate;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private Genre softwareEng;
	private Genre databases;

	@BeforeEach
	void setUp() {
		reset(embeddingModel);
		bookEmbeddingRepository.deleteAll();
		bookRepository.deleteAll();
		genreRepository.deleteAll();

		if (redis.isRunning()) {
			var keys = stringRedisTemplate.keys("catalog:emb:*");
			if (keys != null && !keys.isEmpty()) {
				stringRedisTemplate.delete(keys);
			}
		}

		softwareEng = genreRepository.save(createGenre("Software Engineering"));
		databases = genreRepository.save(createGenre("Databases"));
	}

	@Test
	@Order(1)
	@DisplayName("Scenario A: Query embedding is cached in Redis and reused across filter combinations and /search/semantic")
	void scenarioA_queryEmbeddingReusedAcrossFiltersAndEndpoints() {
		Book cleanCode = saveBook("Clean Code", "Agile software craftsmanship.", "978-0-13-235088-4", 44.0,
				List.of(softwareEng));
		upsertBasisEmbedding(cleanCode, 0);

		when(embeddingModel.embed("clean code")).thenReturn(basisVector(0));

		// Request 1: cache MISS -> calls EmbeddingModel once
		Page<BookDto> first = bookService.getFilteredBooks("clean code", null, null, null, null, null, "title", "asc",
				0, 10, SearchMode.HYBRID);
		assertThat(first.getContent()).extracting(BookDto::id).containsExactly(cleanCode.getId());
		verify(embeddingModel, times(1)).embed("clean code");

		// Request 2: normalized equivalent with genre filter -> cache HIT (0 new
		// EmbeddingModel calls)
		Page<BookDto> second = bookService.getFilteredBooks("  CLEAN   code ", "Software Engineering", null, null, null,
				null, "title", "asc", 0, 10, SearchMode.HYBRID);
		assertThat(second.getContent()).extracting(BookDto::id).containsExactly(cleanCode.getId());

		// Request 3: /search/semantic -> also reuses the same cached query embedding
		List<BookSemanticMatch> third = bookEmbeddingService.searchSimilarBooks("Clean Code", false, null, 5);
		assertThat(third).extracting(BookSemanticMatch::getId).containsExactly(cleanCode.getId());

		verify(embeddingModel, times(1)).embed("clean code");
	}

	@Test
	@Order(2)
	@DisplayName("Scenario C: Newly indexed book is returned on cached query while PostgreSQL executes and Ollama is not called again")
	void scenarioC_newlyIndexedBookVisibleWithoutRecomputingEmbedding() {
		Book firstBook = saveBook("Distributed Systems Basics", "Intro to distributed systems.", "978-0-00-000031-1",
				35.0, List.of(databases));
		upsertBasisEmbedding(firstBook, 1);

		when(embeddingModel.embed("distributed systems")).thenReturn(basisVector(1));

		Page<BookDto> initial = bookService.getFilteredBooks("distributed systems", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);
		assertThat(initial.getContent()).extracting(BookDto::id).containsExactly(firstBook.getId());
		verify(embeddingModel, times(1)).embed("distributed systems");

		// Index a brand-new book AFTER the query embedding was cached
		Book newBook = saveBook("Designing Data-Intensive Applications", "Reliable distributed systems.",
				"978-0-00-000032-2", 50.0, List.of(databases));
		upsertBasisEmbedding(newBook, 1);

		Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		stats.clear();

		Page<BookDto> afterNewBook = bookService.getFilteredBooks("distributed systems", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);

		// Verify BOTH: PostgreSQL executed again AND new book is returned with 0
		// additional EmbeddingModel calls
		assertThat(stats.getPrepareStatementCount()).isGreaterThanOrEqualTo(1);
		assertThat(afterNewBook.getContent()).extracting(BookDto::id)
				.containsExactlyInAnyOrder(firstBook.getId(), newBook.getId());
		verify(embeddingModel, times(1)).embed("distributed systems");
	}

	@Test
	@Order(3)
	@DisplayName("Scenario B: When Redis is unavailable, search fails open to EmbeddingModel within bounded latency")
	void scenarioB_redisUnavailable_failsOpenWithinBoundedLatency() {
		Book resilientBook = saveBook("Release It!", "Circuit breakers and resilient production releases.",
				"978-0-00-000033-3", 43.0, List.of(softwareEng));
		upsertBasisEmbedding(resilientBook, 2);

		when(embeddingModel.embed("resilient production")).thenReturn(basisVector(2));

		redis.stop();

		long startNanos = System.nanoTime();
		Page<BookDto> result = bookService.getFilteredBooks("resilient production", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);
		long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;

		assertThat(result.getContent()).extracting(BookDto::id).containsExactly(resilientBook.getId());
		verify(embeddingModel, times(1)).embed("resilient production");
		assertThat(elapsedMs).isLessThan(3000L);
	}

	private Genre createGenre(String name) {
		Genre g = new Genre();
		g.setName(name);
		return g;
	}

	private Book saveBook(String title, String description, String isbn, double price, List<Genre> genres) {
		Book book = new Book();
		book.setTitle(title);
		book.setDescription(description);
		book.setIsbn(isbn);
		book.setPrice(price);
		book.setStock(10);
		book.setPublishedDate(LocalDate.of(2023, 1, 1));
		book.setPurchaseCount(10);
		book.setImagePath("cover.jpg");
		book.setAuthors(new ArrayList<>());
		book.setGenres(new ArrayList<>(genres));
		return bookRepository.save(book);
	}

	private void upsertBasisEmbedding(Book book, int dim) {
		bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, book.getTitle(),
				EmbeddingVectorFormatter.format(basisVector(dim)), MODEL_NAME);
	}

	private float[] basisVector(int dim) {
		float[] v = new float[768];
		v[dim] = 1.0f;
		return v;
	}

}
