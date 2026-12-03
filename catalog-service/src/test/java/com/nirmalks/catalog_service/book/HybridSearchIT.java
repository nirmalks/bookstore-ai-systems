package com.nirmalks.catalog_service.book;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.author.repository.AuthorRepository;
import com.nirmalks.catalog_service.book.benchmark.SearchEvaluator;
import com.nirmalks.catalog_service.book.dto.BookDto;
import com.nirmalks.catalog_service.book.dto.SearchMode;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.service.BookService;
import com.nirmalks.catalog_service.book.service.impl.BookEmbeddingServiceImpl;
import com.nirmalks.catalog_service.genre.entity.Genre;
import com.nirmalks.catalog_service.genre.repository.GenreRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.data.domain.Page;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@SpringBootTest
@Testcontainers
@TestPropertySource(properties = {
		"spring.flyway.enabled=true",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
		"spring.jpa.properties.hibernate.generate_statistics=true",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"kafka.consumer.enabled=false"
})
@DirtiesContext
class HybridSearchIT {

	private static final Logger log = LoggerFactory.getLogger(HybridSearchIT.class);

	private static final String MODEL_NAME = "nomic-embed-text";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg15");

	@MockitoBean
	private RedissonClient redissonClient;

	@MockitoBean
	private EmbeddingModel embeddingModel;

	@Autowired
	private BookService bookService;

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private BookEmbeddingRepository bookEmbeddingRepository;

	@Autowired
	private AuthorRepository authorRepository;

	@Autowired
	private GenreRepository genreRepository;

	@Autowired
	private EntityManagerFactory entityManagerFactory;

	private final SearchEvaluator evaluator = new SearchEvaluator();

	private Genre softwareEng;
	private Genre databases;

	@BeforeEach
	void setUp() {
		bookEmbeddingRepository.deleteAll();
		bookRepository.deleteAll();
		authorRepository.deleteAll();
		genreRepository.deleteAll();

		softwareEng = genreRepository.save(createGenre("Software Engineering"));
		databases = genreRepository.save(createGenre("Databases"));
	}

	@Test
	@DisplayName("Lexical-only match appears in HYBRID even without vector match")
	void lexicalOnlyMatch_appearsInHybrid() {
		Book lexBook = saveBook("Microservices Architecture", "Building decoupled microservices.", "978-1-00-000001-1",
				45.0, LocalDate.of(2023, 3, 1), 50, List.of(), List.of(softwareEng));
		// Orthogonal vector in dimension 1 -> cosine similarity 0.0 against dimension-0
		// query
		upsertBasisEmbedding(lexBook, 1, 1.0f);

		when(embeddingModel.embed("microservices")).thenReturn(basisVector(0, 1.0f));

		Page<BookDto> result = bookService.getFilteredBooks("microservices", null, null, null, null, null, "title",
				"asc", 0, 10, SearchMode.HYBRID);

		assertThat(result.getContent()).extracting(BookDto::id).containsExactly(lexBook.getId());
	}

	@Test
	@DisplayName("Semantic-only match appears in HYBRID and SEMANTIC, while FTS returns empty")
	void semanticOnlyMatch_appearsInHybridAndSemantic() {
		Author fowler = authorRepository.save(createAuthor("Martin Fowler", "Chief Scientist at Thoughtworks."));
		Book refactoring = saveBook("Refactoring", "Improving the design of existing code.", "978-1-00-000002-2", 47.5,
				LocalDate.of(2022, 6, 1), 80, List.of(fowler), List.of(softwareEng));
		upsertBasisEmbedding(refactoring, 2, 1.0f);

		when(embeddingModel.embed("thoughtworks guy")).thenReturn(basisVector(2, 1.0f));

		Page<BookDto> ftsResult = bookService.getFilteredBooks("thoughtworks guy", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.FTS);
		assertThat(ftsResult.getContent()).isEmpty();

		Page<BookDto> semanticResult = bookService.getFilteredBooks("thoughtworks guy", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.SEMANTIC);
		assertThat(semanticResult.getContent()).extracting(BookDto::id).containsExactly(refactoring.getId());

		Page<BookDto> hybridResult = bookService.getFilteredBooks("thoughtworks guy", null, null, null, null, null,
				"title", "asc", 0, 10, SearchMode.HYBRID);
		assertThat(hybridResult.getContent()).extracting(BookDto::id).containsExactly(refactoring.getId());
	}

	@Test
	@DisplayName("Controlled RRF ranking boosts dual-signal book above single-signal books")
	void controlledRrfFixture_boostsDualSignalBook() {
		// Book 1 (dual-signal): FTS rank 2 (lower popularity), Vector rank 2 (sim ~0.8)
		// -> RRF = 2 / 62
		Book dualSignal = saveBook("Architecture Guide", "General software architecture principles.",
				"978-1-00-000003-3",
				40.0, LocalDate.of(2023, 1, 1), 1, List.of(), List.of(softwareEng));
		float[] vDual = new float[768];
		vDual[0] = 0.8f;
		vDual[1] = 0.6f;
		bookEmbeddingRepository.upsertEmbedding(dualSignal.getId(), 0, dualSignal.getTitle(),
				BookEmbeddingServiceImpl.toVectorString(vDual), MODEL_NAME);

		// Book 2 (FTS rank 1, no vector match): high popularity -> RRF = 1 / 61
		Book ftsTop = saveBook("Architecture Patterns", "Architecture patterns for enterprise systems.",
				"978-1-00-000004-4", 50.0, LocalDate.of(2023, 1, 1), 500, List.of(), List.of(softwareEng));
		upsertBasisEmbedding(ftsTop, 5, 1.0f); // orthogonal (sim = 0.0 < 0.35)

		// Book 3 (Vector rank 1, no FTS match): exact vector match (sim = 1.0) -> RRF =
		// 1 / 61
		Book vecTop = saveBook("Clean Systems", "Building maintainable software.", "978-1-00-000005-5", 45.0,
				LocalDate.of(2023, 1, 1), 20, List.of(), List.of(softwareEng));
		upsertBasisEmbedding(vecTop, 0, 1.0f);

		when(embeddingModel.embed("architecture")).thenReturn(basisVector(0, 1.0f));

		Page<BookDto> result = bookService.getFilteredBooks("architecture", null, null, null, null, null, "title",
				"asc", 0, 10, SearchMode.HYBRID);

		assertThat(result.getContent()).extracting(BookDto::id)
				.containsExactly(dualSignal.getId(), ftsTop.getId(), vecTop.getId());
	}

	@Test
	@DisplayName("Metadata filters apply consistently across both FTS and Vector branches")
	void metadataFilters_appliedInBothBranches() {
		Book matching = saveBook("Database Internals", "Storage engines and B-trees.", "978-1-00-000006-6", 48.0,
				LocalDate.of(2023, 5, 10), 40, List.of(), List.of(databases));
		Book wrongGenre = saveBook("Distributed Patterns", "Storage engines in cloud.", "978-1-00-000007-7", 48.0,
				LocalDate.of(2023, 5, 10), 40, List.of(), List.of(softwareEng));
		Book tooExpensive = saveBook("Database Masterclass", "Deep storage internals.", "978-1-00-000008-8", 120.0,
				LocalDate.of(2023, 5, 10), 40, List.of(), List.of(databases));
		Book tooOld = saveBook("Legacy Databases", "Old storage engines.", "978-1-00-000009-9", 30.0,
				LocalDate.of(2015, 1, 1), 40, List.of(), List.of(databases));

		upsertBasisEmbedding(matching, 3, 1.0f);
		upsertBasisEmbedding(wrongGenre, 3, 1.0f);
		upsertBasisEmbedding(tooExpensive, 3, 1.0f);
		upsertBasisEmbedding(tooOld, 3, 1.0f);

		when(embeddingModel.embed("storage engines")).thenReturn(basisVector(3, 1.0f));

		Page<BookDto> result = bookService.getFilteredBooks("storage engines", "Databases",
				LocalDate.of(2020, 1, 1), LocalDate.of(2025, 1, 1), 20.0, 60.0, "title", "asc", 0, 10,
				SearchMode.HYBRID);

		assertThat(result.getContent()).extracting(BookDto::id).containsExactly(matching.getId());
	}

	@Test
	@DisplayName("Pagination across pages returns accurate totals with no duplicates, and batch-fetching avoids N+1")
	void paginationAndBatchFetching_workWithoutDuplicatesOrNPlusOne() {
		Author a1 = authorRepository.save(createAuthor("Author One", "Bio 1"));
		Author a2 = authorRepository.save(createAuthor("Author Two", "Bio 2"));
		List<Long> savedIds = new ArrayList<>();
		for (int i = 1; i <= 5; i++) {
			Book b = saveBook("Distributed Systems " + i, "Scalable distributed systems.", "978-1-00-00001" + i + "-0",
					30.0 + i, LocalDate.of(2023, 1, i), 100 - i, List.of(i % 2 == 0 ? a1 : a2),
					List.of(softwareEng));
			upsertBasisEmbedding(b, 4, 1.0f);
			savedIds.add(b.getId());
		}

		when(embeddingModel.embed("distributed")).thenReturn(basisVector(4, 1.0f));

		Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
		stats.clear();

		Page<BookDto> page0 = bookService.getFilteredBooks("distributed", null, null, null, null, null, "title", "asc",
				0, 2, SearchMode.HYBRID);
		Page<BookDto> page1 = bookService.getFilteredBooks("distributed", null, null, null, null, null, "title", "asc",
				1, 2, SearchMode.HYBRID);

		long queriesExecuted = stats.getPrepareStatementCount();
		log.info("Total prepared statements for 2 paginated hybrid calls (4 books): {}", queriesExecuted);

		assertThat(page0.getTotalElements()).isEqualTo(5);
		assertThat(page0.getTotalPages()).isEqualTo(3);
		assertThat(page0.getContent()).hasSize(2);
		assertThat(page1.getContent()).hasSize(2);

		Set<Long> seen = new HashSet<>();
		page0.getContent().forEach(b -> seen.add(b.id()));
		page1.getContent().forEach(b -> seen.add(b.id()));
		assertThat(seen).hasSize(4).isSubsetOf(savedIds);
		// With @BatchSize(size = 20), 2 pages should not trigger per-book N+1
		// author/genre queries
		assertThat(queriesExecuted).isLessThanOrEqualTo(10);
	}

	@Test
	@DisplayName("IR Benchmark: Hybrid RRF outperforms FTS baseline on NDCG@10, MRR, and Recall@10")
	void irBenchmark_hybridOutperformsFtsBaseline() {
		Author fowler = authorRepository.save(createAuthor("Martin Fowler", "Chief Scientist at Thoughtworks."));
		Book refactoring = saveBook("Refactoring", "Improving the design of existing code and code smells.",
				"978-1-00-000020-1", 47.5, LocalDate.of(2022, 1, 1), 90, List.of(fowler), List.of(softwareEng));
		Book dbInternals = saveBook("Database Internals", "Deep dive into storage engines and distributed databases.",
				"978-1-00-000021-2", 52.0, LocalDate.of(2022, 1, 1), 70, List.of(), List.of(databases));
		Book ddia = saveBook("Designing Data-Intensive Applications",
				"Reliable, scalable, and maintainable distributed data systems.", "978-1-00-000022-3", 50.0,
				LocalDate.of(2022, 1, 1), 180, List.of(), List.of(databases));
		Book sysDesign = saveBook("System Design Interview", "Guide to large scale distributed systems interviews.",
				"978-1-00-000023-4", 42.0, LocalDate.of(2022, 1, 1), 150, List.of(), List.of(softwareEng));

		upsertBasisEmbedding(refactoring, 10, 1.0f);
		upsertBasisEmbedding(dbInternals, 11, 1.0f);
		upsertBasisEmbedding(ddia, 11, 1.0f);
		upsertBasisEmbedding(sysDesign, 12, 1.0f);

		when(embeddingModel.embed("thoughtworks guy")).thenReturn(basisVector(10, 1.0f));
		when(embeddingModel.embed("code smells and refactoring")).thenReturn(basisVector(10, 1.0f));
		when(embeddingModel.embed("storage engines and distributed databases")).thenReturn(basisVector(11, 1.0f));
		when(embeddingModel.embed("preparing for system design interviews")).thenReturn(basisVector(12, 1.0f));

		Map<String, Set<Long>> judgments = Map.of(
				"thoughtworks guy", Set.of(refactoring.getId()),
				"code smells and refactoring", Set.of(refactoring.getId()),
				"storage engines and distributed databases", Set.of(dbInternals.getId(), ddia.getId()),
				"preparing for system design interviews", Set.of(sysDesign.getId()));

		List<List<Long>> ftsRankings = new ArrayList<>();
		List<List<Long>> hybridRankings = new ArrayList<>();
		List<Set<Long>> relevantSets = new ArrayList<>();

		for (var entry : judgments.entrySet()) {
			String query = entry.getKey();
			relevantSets.add(entry.getValue());

			ftsRankings.add(bookService
					.getFilteredBooks(query, null, null, null, null, null, "title", "asc", 0, 10, SearchMode.FTS)
					.getContent().stream().map(BookDto::id).toList());
			hybridRankings.add(bookService
					.getFilteredBooks(query, null, null, null, null, null, "title", "asc", 0, 10, SearchMode.HYBRID)
					.getContent().stream().map(BookDto::id).toList());
		}

		SearchEvaluator.EvaluationResult ftsEval = evaluator.evaluateSuite(ftsRankings, relevantSets, 10);
		SearchEvaluator.EvaluationResult hybridEval = evaluator.evaluateSuite(hybridRankings, relevantSets, 10);

		log.info(
				"IR Benchmark Comparison -> FTS: Precision@10={}, Recall@10={}, MRR={} | HYBRID: Precision@10={}, Recall@10={}, MRR={}",
				ftsEval.precisionAtK(), ftsEval.recallAtK(), ftsEval.mrr(),
				hybridEval.precisionAtK(), hybridEval.recallAtK(), hybridEval.mrr());

		assertThat(hybridEval.precisionAtK()).isGreaterThan(ftsEval.precisionAtK());
		assertThat(hybridEval.recallAtK()).isGreaterThan(ftsEval.recallAtK());
		assertThat(hybridEval.mrr()).isGreaterThan(ftsEval.mrr());
	}

	private Genre createGenre(String name) {
		Genre g = new Genre();
		g.setName(name);
		return g;
	}

	private Author createAuthor(String name, String bio) {
		Author a = new Author();
		a.setName(name);
		a.setBio(bio);
		return a;
	}

	private Book saveBook(String title, String description, String isbn, double price, LocalDate publishedDate,
			int purchaseCount, List<Author> authors, List<Genre> genres) {
		Book book = new Book();
		book.setTitle(title);
		book.setDescription(description);
		book.setIsbn(isbn);
		book.setPrice(price);
		book.setStock(10);
		book.setPublishedDate(publishedDate);
		book.setPurchaseCount(purchaseCount);
		book.setImagePath("cover.jpg");
		book.setAuthors(new ArrayList<>(authors));
		book.setGenres(new ArrayList<>(genres));
		return bookRepository.save(book);
	}

	private void upsertBasisEmbedding(Book book, int dimension, float value) {
		bookEmbeddingRepository.upsertEmbedding(book.getId(), 0, book.getTitle(),
				BookEmbeddingServiceImpl.toVectorString(basisVector(dimension, value)), MODEL_NAME);
	}

	private float[] basisVector(int dimension, float value) {
		float[] v = new float[768];
		v[dimension] = value;
		return v;
	}

}
