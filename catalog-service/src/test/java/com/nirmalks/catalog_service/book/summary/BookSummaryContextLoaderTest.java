package com.nirmalks.catalog_service.book.summary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.book.dto.BookSummaryContext;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.genre.entity.Genre;

import exceptions.ResourceNotFoundException;

@ExtendWith(MockitoExtension.class)
class BookSummaryContextLoaderTest {

	@Mock
	private BookRepository bookRepository;

	@InjectMocks
	private BookSummaryContextLoader loader;

	@Test
	void loadsImmutableSortedContextWithoutLeakingEntities() {
		Author martin = new Author();
		martin.setName("Martin Fowler");
		Author kent = new Author();
		kent.setName("Kent Beck");

		Genre architecture = new Genre();
		architecture.setName("Software Architecture");
		Genre engineering = new Genre();
		engineering.setName("Software Engineering");

		Book book = new Book();
		book.setId(42L);
		book.setTitle("  Refactoring  ");
		book.setDescription("  Improving the design of existing code.  ");
		book.setAuthors(List.of(martin, kent));
		book.setGenres(List.of(engineering, architecture));

		when(bookRepository.findByIdWithAuthors(42L)).thenReturn(Optional.of(book));
		when(bookRepository.findByIdWithGenres(42L)).thenReturn(Optional.of(book));

		BookSummaryContext context = loader.loadContext(42L);

		assertThat(context.bookId()).isEqualTo(42L);
		assertThat(context.title()).isEqualTo("Refactoring");
		assertThat(context.description()).isEqualTo("Improving the design of existing code.");
		assertThat(context.authors()).containsExactly("Kent Beck", "Martin Fowler");
		assertThat(context.genres()).containsExactly("Software Architecture", "Software Engineering");
		verify(bookRepository).findByIdWithAuthors(42L);
		verify(bookRepository).findByIdWithGenres(42L);
	}

	@Test
	void throwsResourceNotFoundWhenBookMissing() {
		when(bookRepository.findByIdWithAuthors(999L)).thenReturn(Optional.empty());

		assertThatThrownBy(() -> loader.loadContext(999L))
				.isInstanceOf(ResourceNotFoundException.class);
	}
}
