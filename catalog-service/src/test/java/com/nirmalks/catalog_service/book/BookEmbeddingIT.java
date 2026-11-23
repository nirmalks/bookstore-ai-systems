package com.nirmalks.catalog_service.book;

import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers
@TestPropertySource(properties = {
		"spring.flyway.enabled=true",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"kafka.consumer.enabled=false"
})
@DirtiesContext
class BookEmbeddingIT {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg15");

	@MockitoBean
	private RedissonClient redissonClient;

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private BookEmbeddingRepository bookEmbeddingRepository;

	@PersistenceContext
	private EntityManager entityManager;

	private static final String MODEL_NAME = "text-embedding-3-small";

	@BeforeEach
	void setUp() {
		bookEmbeddingRepository.deleteAll();
		bookRepository.deleteAll();
	}

	@Test
	@DisplayName("Test 1: pgvector extension is installed and active in PostgreSQL")
	void shouldVerifyPgvectorExtensionIsInstalledAndActive() {
		@SuppressWarnings("unchecked")
		List<Object[]> rows = entityManager
				.createNativeQuery("SELECT extname, extversion FROM pg_extension WHERE extname = 'vector'")
				.getResultList();

		assertThat(rows).isNotEmpty();
		Object[] row = rows.get(0);
		assertThat(row[0]).isEqualTo("vector");
		assertThat(row[1]).isNotNull();
	}

	@Test
	@DisplayName("Test 2: Nearest-neighbor search orders closest mock vector first")
	void shouldUpsertAndRetrieveNearestNeighborVectors() {
		// Book 1: "The Alchemist" (mock vector coordinate 0.01)
		Book book1 = bookRepository.save(createBook("The Alchemist", "A philosophical novel by Paulo Coelho.",
				"978-0-06-112241-5", 499.99, 10));
		String vector1 = createMockVector(0.01f);
		bookEmbeddingRepository.upsertEmbedding(book1.getId(), 0, book1.getDescription(), vector1, MODEL_NAME);

		// Book 2: "Harry Potter" (mock vector coordinate 0.05)
		Book book2 = bookRepository.save(createBook("Harry Potter", "The first book in Harry Potter series.",
				"978-0-74-753269-9", 899.99, 15));
		String vector2 = createMockVector(0.05f);
		bookEmbeddingRepository.upsertEmbedding(book2.getId(), 0, book2.getDescription(), vector2, MODEL_NAME);

		// Query vector with coordinate 0.012 (geometrically closer to 0.01 than to 0.05)
		String queryVector = createMockVector(0.012f);

		List<BookSemanticMatch> results = bookEmbeddingRepository.searchSimilarBooks(queryVector, MODEL_NAME, false, null, 5);

		assertThat(results).hasSize(2);
		// Book 1 is closer to 0.012 than Book 2
		assertThat(results.get(0).getTitle()).isEqualTo("The Alchemist");
		assertThat(results.get(0).getSimilarity()).isGreaterThan(0.99);
		assertThat(results.get(1).getTitle()).isEqualTo("Harry Potter");
	}

	@Test
	@DisplayName("Test 3: Enforce transactional business filters (stock and price) with vector search")
	void shouldEnforceTransactionalFiltersWithVectorSearch() {
		// In-stock, affordable book
		Book bookA = bookRepository.save(createBook("Accessible Guide", "Great book", "978-8-00-000001-1", 45.0, 10));
		bookEmbeddingRepository.upsertEmbedding(bookA.getId(), 0, "Accessible Guide", createMockVector(0.02f), MODEL_NAME);

		// Out-of-stock book
		Book bookB = bookRepository.save(createBook("Out of Stock Book", "Great book", "978-8-00-000002-2", 45.0, 0));
		bookEmbeddingRepository.upsertEmbedding(bookB.getId(), 0, "Out of Stock Book", createMockVector(0.01f), MODEL_NAME);

		// Expensive book (> $100)
		Book bookC = bookRepository.save(createBook("Expensive Book", "Great book", "978-8-00-000003-3", 150.0, 10));
		bookEmbeddingRepository.upsertEmbedding(bookC.getId(), 0, "Expensive Book", createMockVector(0.01f), MODEL_NAME);

		// Target: inStockOnly=true, maxPrice=100.0
		String queryVector = createMockVector(0.01f);
		List<BookSemanticMatch> results = bookEmbeddingRepository.searchSimilarBooks(queryVector, MODEL_NAME, true, 100.0, 5);

		assertThat(results).hasSize(1);
		assertThat(results.get(0).getTitle()).isEqualTo("Accessible Guide");
	}

	@Test
	@DisplayName("Test 4: Enforce model isolation in vector search")
	void shouldEnforceModelIsolationInVectorSearch() {
		Book book = bookRepository.save(createBook("Multi Model Book", "Description", "978-8-00-000004-4", 50.0, 5));
		bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, "Description", createMockVector(0.01f), "other-model-v2");

		List<BookSemanticMatch> results = bookEmbeddingRepository.searchSimilarBooks(createMockVector(0.01f), MODEL_NAME, false, null, 5);

		assertThat(results).isEmpty();
	}

	@Test
	@DisplayName("Test 5: Cascade delete removes embeddings when book is deleted")
	void shouldCascadeDeleteEmbeddingWhenBookIsDeleted() {
		Book book = bookRepository.save(createBook("Temporary Book", "Description", "978-8-00-000005-5", 30.0, 5));
		bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, "Description", createMockVector(0.01f), MODEL_NAME);

		assertThat(bookEmbeddingRepository.count()).isEqualTo(1);

		bookRepository.deleteById(book.getId());

		assertThat(bookEmbeddingRepository.count()).isZero();
	}

	@Test
	@DisplayName("Test 6: Upsert handles updates idempotently on conflict")
	void shouldHandleUpsertIdempotencyOnConflict() {
		Book book = bookRepository.save(createBook("Idempotent Book", "Initial content", "978-8-00-000006-6", 30.0, 5));

		int firstInsert = bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, "Initial content",
				createMockVector(0.01f), MODEL_NAME);
		assertThat(firstInsert).isEqualTo(1);

		int secondUpdate = bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, "Updated content",
				createMockVector(0.02f), MODEL_NAME);
		assertThat(secondUpdate).isEqualTo(1);

		assertThat(bookEmbeddingRepository.count()).isEqualTo(1);
	}

	private Book createBook(String title, String description, String isbn, Double price, Integer stock) {
		Book book = new Book();
		book.setTitle(title);
		book.setDescription(description);
		book.setIsbn(isbn);
		book.setPrice(price);
		book.setStock(stock);
		book.setPurchaseCount(0);
		book.setPublishedDate(LocalDate.of(2024, 1, 1));
		book.setImagePath("cover.jpg");
		book.setAuthors(new ArrayList<>());
		book.setGenres(new ArrayList<>());
		return book;
	}

	private String createMockVector(float fillValue) {
		StringBuilder sb = new StringBuilder("[");
		for (int i = 0; i < 1536; i++) {
			if (i > 0) sb.append(",");
			sb.append(fillValue);
		}
		sb.append("]");
		return sb.toString();
	}

}
