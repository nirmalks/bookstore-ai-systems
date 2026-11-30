package com.nirmalks.catalog_service.book.service.impl;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.genre.entity.Genre;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BookEmbeddingServiceImplTest {

	@Mock
	private BookRepository bookRepository;

	@Mock
	private BookEmbeddingRepository bookEmbeddingRepository;

	@Mock
	private EmbeddingModel embeddingModel;

	private BookEmbeddingServiceImpl embeddingService;

	private static final String MODEL_NAME = "nomic-embed-text";

	@BeforeEach
	void setUp() {
		embeddingService = new BookEmbeddingServiceImpl(bookRepository, bookEmbeddingRepository, embeddingModel,
				MODEL_NAME);
	}

	@Test
	@DisplayName("generateAndSaveEmbedding embeds chunk and upserts into repository")
	void generateAndSaveEmbedding_success() {
		Book book = createSampleBook(1L, "Design Patterns", "Gang of Four", "Software", "Classic patterns book");
		float[] mockVector = new float[] { 0.1f, 0.2f, 0.3f };
		when(embeddingModel.embed(anyString())).thenReturn(mockVector);
		when(bookEmbeddingRepository.upsertEmbedding(eq(1L), eq(0), anyString(), eq("[0.1,0.2,0.3]"), eq(MODEL_NAME)))
				.thenReturn(1);

		embeddingService.generateAndSaveEmbedding(book);

		verify(embeddingModel).embed(contains("Design Patterns"));
		verify(bookEmbeddingRepository).upsertEmbedding(eq(1L), eq(0), contains("Gang of Four"), eq("[0.1,0.2,0.3]"),
				eq(MODEL_NAME));
	}

	@Test
	@DisplayName("generateAndSaveEmbedding skips book with empty content")
	void generateAndSaveEmbedding_emptyContent_skipped() {
		Book emptyBook = new Book();
		emptyBook.setId(2L);

		embeddingService.generateAndSaveEmbedding(emptyBook);

		verifyNoInteractions(embeddingModel);
		verifyNoInteractions(bookEmbeddingRepository);
	}

	@Test
	@DisplayName("searchSimilarBooks generates query embedding and delegates to repository")
	void searchSimilarBooks_success() {
		float[] queryVector = new float[] { 0.5f, 0.6f };
		when(embeddingModel.embed("cloud microservices")).thenReturn(queryVector);

		BookSemanticMatch match = mock(BookSemanticMatch.class);
		when(match.getTitle()).thenReturn("Cloud Architecture");
		when(match.getSimilarity()).thenReturn(0.89);

		when(bookEmbeddingRepository.searchSimilarBooks(eq("[0.5,0.6]"), eq(MODEL_NAME), eq(true), eq(50.0), eq(10)))
				.thenReturn(List.of(match));

		List<BookSemanticMatch> results = embeddingService.searchSimilarBooks("cloud microservices", true, 50.0, 10);

		assertThat(results).hasSize(1);
		assertThat(results.get(0).getTitle()).isEqualTo("Cloud Architecture");
		assertThat(results.get(0).getSimilarity()).isEqualTo(0.89);
		verify(embeddingModel).embed("cloud microservices");
	}

	@Test
	@DisplayName("searchSimilarBooks returns empty list for blank query")
	void searchSimilarBooks_blankQuery_returnsEmpty() {
		List<BookSemanticMatch> results = embeddingService.searchSimilarBooks("   ", false, null, 5);

		assertThat(results).isEmpty();
		verifyNoInteractions(embeddingModel);
		verifyNoInteractions(bookEmbeddingRepository);
	}

	@Test
	@DisplayName("backfillAllEmbeddings iterates all books and returns processed count")
	void backfillAllEmbeddings_success() {
		Book book1 = createSampleBook(1L, "Book One", "Author A", "Genre A", "Desc A");
		Book book2 = createSampleBook(2L, "Book Two", "Author B", "Genre B", "Desc B");
		when(bookRepository.findAllWithAuthors()).thenReturn(List.of(book1, book2));
		when(bookRepository.findAllWithGenres()).thenReturn(List.of(book1, book2));

		float[] mockVector = new float[] { 0.1f };
		when(embeddingModel.embed(anyString())).thenReturn(mockVector);

		int count = embeddingService.backfillAllEmbeddings();

		assertThat(count).isEqualTo(2);
		verify(bookRepository).findAllWithAuthors();
		verify(bookRepository).findAllWithGenres();
		verify(bookEmbeddingRepository, times(2)).upsertEmbedding(anyLong(), eq(0), anyString(), anyString(),
				eq(MODEL_NAME));
	}

	@Test
	@DisplayName("buildChunkContent combines title, authors, genres, and description")
	void buildChunkContent_formatsProperly() {
		Book book = createSampleBook(5L, "Clean Code", "Robert Martin", "Technical",
				"A handbook of agile software craftsmanship");
		String chunk = embeddingService.buildChunkContent(book);

		assertThat(chunk)
				.contains("Title: Clean Code.")
				.contains("Authors: Robert Martin.")
				.contains("Genres: Technical.")
				.contains("Description: A handbook of agile software craftsmanship");
	}

	@Test
	@DisplayName("buildChunkContent includes author bio when present")
	void buildChunkContent_includesAuthorBio() {
		Book book = createSampleBook(19L, "Refactoring", "Martin Fowler", "Software Engineering",
				"Improving existing code");
		book.getAuthors().get(0).setBio("Chief Scientist at Thoughtworks");

		String chunk = embeddingService.buildChunkContent(book);

		assertThat(chunk)
				.contains("Authors: Martin Fowler (Chief Scientist at Thoughtworks).")
				.contains("Title: Refactoring.")
				.contains("Genres: Software Engineering.");
	}

	@Test
	@DisplayName("toVectorString converts float array to PostgreSQL vector literal syntax")
	void toVectorString_formatsCorrectly() {
		float[] vector = new float[] { 0.123f, -0.456f, 0.0f };
		String result = embeddingService.toVectorString(vector);

		assertThat(result).isEqualTo("[0.123,-0.456,0.0]");
	}

	private Book createSampleBook(Long id, String title, String authorName, String genreName, String description) {
		Book book = new Book();
		book.setId(id);
		book.setTitle(title);
		book.setDescription(description);

		Author author = new Author();
		author.setName(authorName);
		book.setAuthors(List.of(author));

		Genre genre = new Genre();
		genre.setName(genreName);
		book.setGenres(List.of(genre));

		return book;
	}

}
