package com.nirmalks.catalog_service.book.summary;

import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.nirmalks.catalog_service.author.entity.Author;
import com.nirmalks.catalog_service.book.dto.BookSummaryContext;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.genre.entity.Genre;

import exceptions.ResourceNotFoundException;

/**
 * Loads book metadata inside a short read-only transaction and returns an
 * immutable
 * {@link BookSummaryContext} snapshot so no JPA entity or DB connection is held
 * open
 * during Ollama inference.
 */
@Component
public class BookSummaryContextLoader {

	private final BookRepository bookRepository;

	public BookSummaryContextLoader(BookRepository bookRepository) {
		this.bookRepository = bookRepository;
	}

	@Transactional(readOnly = true)
	public BookSummaryContext loadContext(Long bookId) {
		Book book = bookRepository.findByIdWithAuthors(bookId)
				.orElseThrow(() -> new ResourceNotFoundException("Book not found with id: " + bookId));
		bookRepository.findByIdWithGenres(bookId);

		List<String> authors = book.getAuthors() == null ? List.of()
				: book.getAuthors().stream()
						.map(Author::getName)
						.filter(Objects::nonNull)
						.map(String::trim)
						.filter(s -> !s.isEmpty())
						.distinct()
						.sorted()
						.toList();

		List<String> genres = book.getGenres() == null ? List.of()
				: book.getGenres().stream()
						.map(Genre::getName)
						.filter(Objects::nonNull)
						.map(String::trim)
						.filter(s -> !s.isEmpty())
						.distinct()
						.sorted()
						.toList();

		String title = book.getTitle() == null ? "" : book.getTitle().trim();
		String description = book.getDescription() == null ? "" : book.getDescription().trim();

		return new BookSummaryContext(book.getId(), title, authors, genres, description);
	}
}
