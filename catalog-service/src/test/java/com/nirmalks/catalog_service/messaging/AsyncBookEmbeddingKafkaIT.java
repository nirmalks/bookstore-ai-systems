package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.author.repository.AuthorRepository;
import com.nirmalks.catalog_service.book.api.BookRequest;
import com.nirmalks.catalog_service.book.dto.BookDto;
import com.nirmalks.catalog_service.book.entity.BookEmbedding;
import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutboxStatus;
import com.nirmalks.catalog_service.book.event.BookEmbeddingAction;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingOutboxRepository;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.service.BookService;
import com.nirmalks.catalog_service.config.KafkaTopicConfig;
import com.nirmalks.catalog_service.genre.entity.Genre;
import com.nirmalks.catalog_service.genre.repository.GenreRepository;
import com.nirmalks.catalog_service.idempotency.repository.ProcessedEventRepository;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.redisson.api.RedissonClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.cache.CacheManager;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

@SpringBootTest
@Testcontainers
@EmbeddedKafka(partitions = 3, topics = {
		KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS,
		KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS_DLT
})
@TestPropertySource(properties = {
		"spring.flyway.enabled=true",
		"spring.jpa.hibernate.ddl-auto=none",
		"spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect",
		"spring.datasource.driver-class-name=org.postgresql.Driver",
		"spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}",
		"kafka.consumer.enabled=true",
		"embedding.outbox.enabled=true",
		"embedding.outbox.poll-interval-ms=300",
		"spring.kafka.listener.concurrency=1"
})
@DirtiesContext
class AsyncBookEmbeddingKafkaIT {

	private static final String MODEL_NAME = "nomic-embed-text";

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("pgvector/pgvector:pg15");

	@MockitoBean
	private RedissonClient redissonClient;

	@MockitoBean
	private CacheManager cacheManager;

	@MockitoBean
	private EmbeddingModel embeddingModel;

	@Autowired
	private BookService bookService;

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private BookEmbeddingRepository bookEmbeddingRepository;

	@Autowired
	private BookEmbeddingOutboxRepository outboxRepository;

	@Autowired
	private ProcessedEventRepository processedEventRepository;

	@Autowired
	private AuthorRepository authorRepository;

	@Autowired
	private GenreRepository genreRepository;

	@Autowired
	private KafkaTemplate<String, BookEmbeddingEvent> bookEmbeddingKafkaTemplate;

	@Autowired
	private EmbeddedKafkaBroker embeddedKafkaBroker;

	private Author author;
	private Genre genre;

	@BeforeEach
	void setUp() {
		reset(embeddingModel);
		processedEventRepository.deleteAll();
		outboxRepository.deleteAll();
		bookEmbeddingRepository.deleteAll();
		bookRepository.deleteAll();
		authorRepository.deleteAll();
		genreRepository.deleteAll();

		Author a = new Author();
		a.setName("Martin Fowler");
		a.setBio("Chief Scientist at Thoughtworks.");
		author = authorRepository.save(a);

		Genre g = new Genre();
		g.setName("Software Engineering");
		genre = genreRepository.save(g);
	}

	@Test
	@DisplayName("End-to-end createBook and updateBook sync embeddings asynchronously via outbox + Kafka")
	void createAndUpdateBook_syncEmbeddingsViaOutboxAndKafka() {
		when(embeddingModel.embed(anyString())).thenReturn(unitVector(0));

		BookRequest createReq = new BookRequest("Refactoring", List.of(author.getId()), 47.5, 50,
				"978-0-13-475759-9", LocalDate.of(2022, 1, 1), List.of(genre.getId()),
				"Improving the design of existing code.", "refactoring.jpg");
		BookDto created = bookService.createBook(createReq);

		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			List<BookEmbeddingOutbox> outboxRows = outboxRepository.findByBookIdOrderByIdAsc(created.id());
			assertThat(outboxRows).hasSize(1);
			assertThat(outboxRows.get(0).getStatus()).isEqualTo(BookEmbeddingOutboxStatus.PUBLISHED);

			Optional<BookEmbedding> emb = bookEmbeddingRepository
					.findByBookIdAndModelNameAndChunkIndex(created.id(), MODEL_NAME, 0);
			assertThat(emb).isPresent();
			assertThat(emb.get().getBookVersion()).isEqualTo(outboxRows.get(0).getBookVersion());
			assertThat(emb.get().getChunkContent()).contains("Improving the design of existing code.");
			assertThat(processedEventRepository.existsByEventId(outboxRows.get(0).getEventId())).isTrue();
		});

		long createdVersion = outboxRepository.findByBookIdOrderByIdAsc(created.id()).get(0).getBookVersion();

		// Update book -> version increments and embedding updates
		BookRequest updateReq = new BookRequest("Refactoring 2nd Edition", List.of(author.getId()), 49.5, 50,
				"978-0-13-475759-9", LocalDate.of(2022, 1, 1), List.of(genre.getId()),
				"Updated edition with JavaScript examples.", "refactoring2.jpg");
		bookService.updateBook(created.id(), updateReq);

		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			List<BookEmbeddingOutbox> outboxRows = outboxRepository.findByBookIdOrderByIdAsc(created.id());
			assertThat(outboxRows).hasSize(2);
			assertThat(outboxRows.get(1).getAction()).isEqualTo(BookEmbeddingAction.UPDATED);
			assertThat(outboxRows.get(1).getBookVersion()).isGreaterThan(createdVersion);
			assertThat(outboxRows.get(1).getStatus()).isEqualTo(BookEmbeddingOutboxStatus.PUBLISHED);

			Optional<BookEmbedding> emb = bookEmbeddingRepository
					.findByBookIdAndModelNameAndChunkIndex(created.id(), MODEL_NAME, 0);
			assertThat(emb).isPresent();
			assertThat(emb.get().getBookVersion()).isEqualTo(outboxRows.get(1).getBookVersion());
			assertThat(emb.get().getChunkContent()).contains("Refactoring 2nd Edition");
		});
	}

	@Test
	@DisplayName("Stale bookVersion event does not overwrite newer embedding, and duplicate eventId is skipped")
	void staleVersionAndDuplicateEvent_doNotOverwriteNewerEmbedding() throws Exception {
		when(embeddingModel.embed(anyString())).thenReturn(unitVector(1));

		BookRequest createReq = new BookRequest("Clean Code", List.of(author.getId()), 44.0, 20,
				"978-0-13-235088-4", LocalDate.of(2021, 1, 1), List.of(genre.getId()),
				"Agile software craftsmanship.", "cleancode.jpg");
		BookDto created = bookService.createBook(createReq);

		BookRequest updateReq = new BookRequest("Clean Code Revised", List.of(author.getId()), 45.0, 20,
				"978-0-13-235088-4", LocalDate.of(2021, 1, 1), List.of(genre.getId()),
				"Revised edition.", "cleancode2.jpg");
		bookService.updateBook(created.id(), updateReq);

		long latestVersion = outboxRepository.findByBookIdOrderByIdAsc(created.id()).get(1).getBookVersion();

		await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
			Optional<BookEmbedding> emb = bookEmbeddingRepository
					.findByBookIdAndModelNameAndChunkIndex(created.id(), MODEL_NAME, 0);
			assertThat(emb).isPresent();
			assertThat(emb.get().getBookVersion()).isEqualTo(latestVersion);
		});

		// Deliver a stale event (bookVersion = 0) with a brand-new eventId
		String staleEventId = UUID.randomUUID().toString();
		BookEmbeddingEvent staleEvent = new BookEmbeddingEvent(staleEventId, created.id(), 0L,
				BookEmbeddingAction.CREATED, Instant.now());
		bookEmbeddingKafkaTemplate
				.send(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS, String.valueOf(created.id()), staleEvent)
				.get();

		await().atMost(Duration.ofSeconds(10))
				.untilAsserted(() -> assertThat(processedEventRepository.existsByEventId(staleEventId)).isTrue());

		BookEmbedding afterStale = bookEmbeddingRepository
				.findByBookIdAndModelNameAndChunkIndex(created.id(), MODEL_NAME, 0)
				.orElseThrow();
		assertThat(afterStale.getBookVersion()).isEqualTo(latestVersion);
		assertThat(afterStale.getChunkContent()).contains("Clean Code Revised");

		// Re-deliver duplicate eventId -> EmbeddingModel must NOT be called again
		int callsBeforeDuplicate = mockingDetails(embeddingModel).getInvocations().size();
		bookEmbeddingKafkaTemplate
				.send(KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS, String.valueOf(created.id()), staleEvent)
				.get();

		Thread.sleep(800);
		int callsAfterDuplicate = mockingDetails(embeddingModel).getInvocations().size();
		assertThat(callsAfterDuplicate).isEqualTo(callsBeforeDuplicate);
	}

	@Test
	@DisplayName("Persistent Ollama failure routes BookEmbeddingEvent to book-embedding-events.DLT after retries")
	void persistentOllamaFailure_routesToDlt() {
		when(embeddingModel.embed(contains("Failing Book"))).thenThrow(new RuntimeException("Ollama outage"));

		BookRequest req = new BookRequest("Failing Book", List.of(author.getId()), 30.0, 5,
				"978-0-00-000099-9", LocalDate.of(2024, 1, 1), List.of(genre.getId()),
				"Should go to DLT.", "fail.jpg");
		BookDto created = bookService.createBook(req);

		Map<String, Object> consumerProps = KafkaTestUtils.consumerProps("dlt-it-group-" + UUID.randomUUID(), "true",
				embeddedKafkaBroker);
		consumerProps.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
		JsonDeserializer<BookEmbeddingEvent> dltDeserializer = new JsonDeserializer<>(BookEmbeddingEvent.class);
		dltDeserializer.addTrustedPackages("com.nirmalks.catalog_service.book.event");
		dltDeserializer.setUseTypeHeaders(false);

		try (Consumer<String, BookEmbeddingEvent> dltConsumer = new DefaultKafkaConsumerFactory<>(consumerProps,
				new StringDeserializer(), dltDeserializer).createConsumer()) {
			embeddedKafkaBroker.consumeFromAnEmbeddedTopic(dltConsumer,
					KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS_DLT);

			await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
				ConsumerRecords<String, BookEmbeddingEvent> records = KafkaTestUtils.getRecords(dltConsumer,
						Duration.ofSeconds(2));
				assertThat(records.count()).isGreaterThanOrEqualTo(1);
				boolean matched = false;
				for (var rec : records) {
					if (rec.value() != null && created.id().equals(rec.value().bookId())) {
						matched = true;
						break;
					}
				}
				assertThat(matched).isTrue();
			});
		}

		assertThat(bookEmbeddingRepository.findByBookIdAndModelNameAndChunkIndex(created.id(), MODEL_NAME, 0))
				.isEmpty();
	}

	private float[] unitVector(int dim) {
		float[] v = new float[768];
		v[dim] = 1.0f;
		return v;
	}

}
