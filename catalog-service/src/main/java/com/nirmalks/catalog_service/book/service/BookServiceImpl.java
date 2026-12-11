package com.nirmalks.catalog_service.book.service;

import com.nirmalks.catalog_service.author.service.AuthorService;
import com.nirmalks.catalog_service.book.BookSpecification;
import com.nirmalks.catalog_service.book.api.BookRequest;
import com.nirmalks.catalog_service.book.config.HybridSearchProperties;
import com.nirmalks.catalog_service.book.dto.BookDto;
import com.nirmalks.catalog_service.book.dto.BookMapper;
import com.nirmalks.catalog_service.book.dto.SearchMode;
import com.nirmalks.catalog_service.book.entity.Book;
import com.nirmalks.catalog_service.book.entity.BookEmbeddingOutbox;
import com.nirmalks.catalog_service.book.event.BookEmbeddingAction;
import com.nirmalks.catalog_service.book.repository.BookEmbeddingOutboxRepository;
import com.nirmalks.catalog_service.book.repository.BookRepository;
import com.nirmalks.catalog_service.book.search.EmbeddingVectorFormatter;
import com.nirmalks.catalog_service.book.search.QueryEmbeddingService;
import com.nirmalks.catalog_service.book.service.impl.BookEmbeddingServiceImpl;
import com.nirmalks.catalog_service.genre.service.GenreService;
import com.nirmalks.catalog_service.idempotency.repository.ProcessedEventRepository;
import com.nirmalks.catalog_service.metrics.BookMetrics;
import common.RequestUtils;
import common.RestPage;
import com.nirmalks.catalog_service.idempotency.entity.ProcessedEvent;
import dto.OrderMessage;
import dto.PageRequestDto;
import exceptions.InsufficientStockException;
import exceptions.ResourceNotFoundException;
import exceptions.ServiceUnavailableException;
import io.micrometer.core.instrument.Timer;
import jakarta.validation.Valid;
import locking.DistributedLockService;
import locking.LockKeys;
import logging.Auditable;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.cache.annotation.Caching;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class BookServiceImpl implements BookService {

	@Autowired
	private BookRepository bookRepository;

	@Autowired
	private AuthorService authorService;

	@Autowired
	private GenreService genreService;

	@Autowired
	private BookMetrics bookMetrics;

	@Autowired
	private DistributedLockService distributedLockService;

	@Autowired
	private ProcessedEventRepository processedEventRepository;

	@Autowired(required = false)
	private EmbeddingModel embeddingModel;

	@Autowired(required = false)
	private HybridSearchProperties hybridSearchProperties;

	@Autowired(required = false)
	private BookEmbeddingOutboxRepository bookEmbeddingOutboxRepository;

	@Autowired(required = false)
	private QueryEmbeddingService queryEmbeddingService;

	private final Logger logger = LoggerFactory.getLogger(BookServiceImpl.class);

	@Override
	@Transactional(readOnly = true)
	@Cacheable(value = "books", key = "#pageRequestDto.page")
	public RestPage<BookDto> getAllBooks(PageRequestDto pageRequestDto) {
		Timer.Sample sample = bookMetrics.startBookQueryTimer();
		try {
			Pageable pageable = RequestUtils.getPageable(pageRequestDto);
			return new RestPage<>(bookRepository.findAll(pageable).map(BookMapper::toDTO));
		} finally {
			bookMetrics.stopBookQueryTimer(sample);
		}
	}

	@Override
	@Transactional(readOnly = true)
	@Cacheable(value = "book", key = "#id")
	public BookDto getBookById(Long id) {
		bookMetrics.incrementBookViews();
		return bookRepository.findById(id)
				.map(BookMapper::toDTO)
				.orElseThrow(() -> new ResourceNotFoundException("Book not found"));
	}

	@Override
	@Transactional
	@CacheEvict(value = { "books", "book" }, allEntries = true)
	@Auditable(action = "CREATE_BOOK", resource = "BOOK", resourceId = "#result.id", detail = "catalog create")
	public BookDto createBook(BookRequest bookRequest) {
		var authors = authorService.getAuthorsByIds(bookRequest.authorIds());
		var genres = genreService.getGenresByIds(bookRequest.genreIds());
		Book savedBook = bookRepository.saveAndFlush(BookMapper.toEntity(bookRequest, authors, genres));
		saveEmbeddingOutbox(savedBook, BookEmbeddingAction.CREATED);
		return BookMapper.toDTO(savedBook);
	}

	@Override
	@Transactional
	@CacheEvict(value = { "books", "book" }, key = "#id")
	@Auditable(action = "UPDATE_BOOK", resource = "BOOK", resourceId = "#id", detail = "catalog update")
	public BookDto updateBook(Long id, BookRequest bookRequest) {
		var existingBook = bookRepository.findById(id)
				.orElseThrow(() -> new ResourceNotFoundException("book not found"));
		var authors = authorService.getAuthorsByIds(bookRequest.authorIds());
		var genres = genreService.getGenresByIds(bookRequest.genreIds());
		Book savedBook = bookRepository.saveAndFlush(BookMapper.toEntity(existingBook, bookRequest, authors, genres));
		saveEmbeddingOutbox(savedBook, BookEmbeddingAction.UPDATED);
		return BookMapper.toDTO(savedBook);
	}

	private void saveEmbeddingOutbox(Book savedBook, BookEmbeddingAction action) {
		if (bookEmbeddingOutboxRepository == null || savedBook.getId() == null) {
			return;
		}
		long bookVersion = savedBook.getVersion() != null ? savedBook.getVersion() : 0L;
		BookEmbeddingOutbox outbox = new BookEmbeddingOutbox(UUID.randomUUID().toString(), savedBook.getId(),
				bookVersion, action);
		bookEmbeddingOutboxRepository.save(outbox);
	}

	@Override
	@Transactional
	@CacheEvict(value = { "books", "book" }, key = "#id")
	@Auditable(action = "DELETE_BOOK", resource = "BOOK", resourceId = "#id", detail = "catalog delete")
	public void deleteBookById(Long id) {
		bookRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("book not found"));
		bookRepository.deleteById(id);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<BookDto> getBooksByGenre(String genre, PageRequestDto pageRequestDto) {
		genreService.validateGenreName(genre);
		var pageable = RequestUtils.getPageable(pageRequestDto);
		var books = bookRepository.findAllByGenresName(genre, pageable);
		return books.map(BookMapper::toDTO);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<BookDto> getBooksByAuthor(Long authorId, PageRequestDto pageRequestDto) {
		authorService.getAuthorById(authorId);
		var pageable = RequestUtils.getPageable(pageRequestDto);
		var books = bookRepository.findAllByAuthorsId(authorId, pageable);
		return books.map(BookMapper::toDTO);
	}

	@Override
	@Transactional
	@Auditable(action = "UPDATE_BOOK_STOCK", resource = "BOOK", resourceId = "#bookId", detail = "manual stock update")
	public void updateBookStock(Long bookId, int quantity) {
		var book = bookRepository.findById(bookId)
				.orElseThrow(() -> new ResourceNotFoundException("Book not found with ID: " + bookId));
		book.setStock(quantity);
		bookRepository.save(book);

		// Alert if stock is low (threshold: 10)
		if (quantity < 10) {
			bookMetrics.recordLowStockAlert(bookId, quantity);
		}
	}

	@Override
	@Transactional(readOnly = true)
	public Page<BookDto> getFilteredBooks(String search, String genre, LocalDate startDate, LocalDate endDate,
			Double minPrice, Double maxPrice, String sortBy, String sortOrder, int page, int size) {
		return getFilteredBooks(search, genre, startDate, endDate, minPrice, maxPrice, sortBy, sortOrder, page, size,
				SearchMode.HYBRID);
	}

	@Override
	@Transactional(readOnly = true)
	public Page<BookDto> getFilteredBooks(String search, String genre, LocalDate startDate, LocalDate endDate,
			Double minPrice, Double maxPrice, String sortBy, String sortOrder, int page, int size, SearchMode mode) {
		validateSearchFilters(startDate, endDate, minPrice, maxPrice, page, size);

		SearchMode effectiveMode = mode != null ? mode : SearchMode.HYBRID;
		Timer.Sample timerSample = bookMetrics != null ? bookMetrics.startHybridSearchTimer() : null;
		boolean fallback = false;

		try {
			Pageable pageable = PageRequest.of(page, size);

			if (search == null || search.isBlank()) {
				Specification<Book> specification = BookSpecification.filterBy(search, genre, startDate, endDate,
						minPrice, maxPrice, sortBy, sortOrder);
				return bookRepository.findAll(specification, pageable).map(BookMapper::toDTO);
			}

			String trimmedQuery = search.trim();
			if (trimmedQuery.length() > 255) {
				throw new IllegalArgumentException("Search query exceeds maximum length of 255 characters");
			}

			HybridSearchProperties props = hybridSearchProperties != null ? hybridSearchProperties
					: new HybridSearchProperties();

			if (effectiveMode == SearchMode.FTS || (effectiveMode == SearchMode.HYBRID && !props.isEnabled())) {
				return bookRepository
						.searchBooksFullText(trimmedQuery, genre, startDate, endDate, minPrice, maxPrice, pageable)
						.map(BookMapper::toDTO);
			}

			if (effectiveMode == SearchMode.SEMANTIC) {
				String queryVector = embedQueryOrThrow(trimmedQuery);
				return bookRepository
						.searchBooksSemantic(queryVector, props.getModelName(), props.getMinSimilarity(), genre,
								startDate, endDate, minPrice, maxPrice, pageable)
						.map(BookMapper::toDTO);
			}

			// HYBRID mode: narrow try/catch strictly around embedding generation
			String queryVector = embedQueryOrNull(trimmedQuery);
			if (queryVector == null) {
				fallback = true;
				if (bookMetrics != null) {
					bookMetrics.incrementHybridSearchFallback(effectiveMode);
				}
				return bookRepository
						.searchBooksFullText(trimmedQuery, genre, startDate, endDate, minPrice, maxPrice, pageable)
						.map(BookMapper::toDTO);
			}

			return bookRepository
					.searchBooksHybridRrf(trimmedQuery, queryVector, props.getModelName(), props.getMinSimilarity(),
							props.getCandidateLimit(), props.getRrfK(), props.getFtsWeight(),
							props.getSemanticWeight(), genre, startDate, endDate, minPrice, maxPrice, pageable)
					.map(BookMapper::toDTO);
		} finally {
			if (bookMetrics != null && timerSample != null) {
				bookMetrics.stopHybridSearchTimer(timerSample, effectiveMode, fallback);
			}
		}
	}

	private void validateSearchFilters(LocalDate startDate, LocalDate endDate, Double minPrice, Double maxPrice,
			int page, int size) {
		if (page < 0) {
			throw new IllegalArgumentException("Page index must be non-negative");
		}
		if (size <= 0) {
			throw new IllegalArgumentException("Page size must be positive");
		}
		if (minPrice != null && maxPrice != null && minPrice > maxPrice) {
			throw new IllegalArgumentException("minPrice cannot be greater than maxPrice");
		}
		if (startDate != null && endDate != null && startDate.isAfter(endDate)) {
			throw new IllegalArgumentException("startDate cannot be after endDate");
		}
	}

	private String embedQueryOrThrow(String trimmedQuery) {
		try {
			if (queryEmbeddingService != null) {
				return queryEmbeddingService.getOrComputeEmbedding(trimmedQuery);
			}
			if (embeddingModel == null) {
				throw new ServiceUnavailableException("Semantic search embedding service is unavailable");
			}
			return EmbeddingVectorFormatter.format(embeddingModel.embed(trimmedQuery));
		} catch (ServiceUnavailableException ex) {
			throw ex;
		} catch (RuntimeException ex) {
			logger.error("Semantic search embedding generation failed (queryLength={}): {}", trimmedQuery.length(),
					ex.getMessage(), ex);
			throw new ServiceUnavailableException("Semantic search is temporarily unavailable");
		}
	}

	private String embedQueryOrNull(String trimmedQuery) {
		try {
			if (queryEmbeddingService != null) {
				return queryEmbeddingService.getOrComputeEmbedding(trimmedQuery);
			}
			if (embeddingModel == null) {
				logger.warn("EmbeddingModel is not configured; falling back to FTS (queryLength={})",
						trimmedQuery.length());
				return null;
			}
			return EmbeddingVectorFormatter.format(embeddingModel.embed(trimmedQuery));
		} catch (RuntimeException ex) {
			logger.warn("Embedding generation failed; falling back to FTS (queryLength={}): {}",
					trimmedQuery.length(), ex.getMessage());
			return null;
		}
	}

	/**
	 * @deprecated Use {@link #reserveStock(Long, int)} instead for saga support.
	 *             This
	 *             method will be removed in a future release.
	 */
	@Deprecated
	@Transactional
	@Caching(evict = { @CacheEvict(value = "books", allEntries = true),
			@CacheEvict(value = "book", allEntries = true) })
	public void updateStock(OrderMessage orderMessage) {
		orderMessage.items().forEach(item -> {

			String lockKey = LockKeys.bookStock(item.bookId());

			distributedLockService.executeWithLock(lockKey, 5, 30, TimeUnit.SECONDS, () -> {
				int rowsUpdated = bookRepository.decrementStock(item.bookId(), item.quantity());

				if (rowsUpdated == 0) {
					bookMetrics.incrementStockReservationFailure();
					throw new RuntimeException("Stock update failed for Book ID: " + item.bookId());
				}

				bookMetrics.incrementStockReservationSuccess();

				// Check if stock is low after decrement
				bookRepository.findById(item.bookId()).ifPresent(book -> {
					if (book.getStock() < 10) {
						bookMetrics.recordLowStockAlert(item.bookId(), book.getStock());
					}
				});
			});

		});
	}

	@Override
	@Transactional
	@CacheEvict(value = { "books", "book" }, allEntries = true)
	@Auditable(action = "RESERVE_STOCK", resource = "BOOK", resourceId = "#bookId", detail = "saga stock reservation")
	public void reserveStock(Long bookId, int quantity) throws InsufficientStockException {
		String lockKey = LockKeys.bookStock(bookId);

		distributedLockService.executeWithLock(lockKey, 5, 30, TimeUnit.SECONDS, () -> {
			Book book = bookRepository.findById(bookId)
					.orElseThrow(() -> new ResourceNotFoundException("Book not found: " + bookId));

			if (book.getStock() < quantity) {
				bookMetrics.incrementStockReservationFailure();
				throw new InsufficientStockException(bookId, quantity, book.getStock(),
						"Insufficient stock for book: " + book.getTitle());
			}

			int rowsUpdated = bookRepository.decrementStock(bookId, quantity);

			if (rowsUpdated == 0) {
				bookMetrics.incrementStockReservationFailure();
				throw new InsufficientStockException(bookId, quantity, 0, "Stock reservation race condition");
			}

			bookMetrics.incrementStockReservationSuccess();

			// Check if stock is low after reservation
			int newStock = book.getStock() - quantity;
			if (newStock < 10) {
				bookMetrics.recordLowStockAlert(bookId, newStock);
			}

			logger.info("Reserved {} units of book {} (remaining: {})", quantity, bookId, newStock);
		});
	}

	@Override
	@Transactional
	@CacheEvict(value = { "books", "book" }, allEntries = true)
	@Auditable(action = "RELEASE_STOCK", resource = "BOOK", resourceId = "#bookId", detail = "saga stock release")
	public void releaseStock(String sagaId, Long bookId, int quantity) {
		String lockKey = LockKeys.bookStock(bookId);

		distributedLockService.executeWithLock(lockKey, 5, 30, TimeUnit.SECONDS, () -> {

			// 1. Check if this sagaId was already released
			String idempotencyKey = "release-" + sagaId + "-" + bookId;
			if (processedEventRepository.existsByEventId(idempotencyKey)) {
				logger.info("Stock already released for sagaId: {}, bookId: {}. Skipping.", sagaId, bookId);
				return;
			}

			int rowsUpdated = bookRepository.incrementStock(bookId, quantity);

			if (rowsUpdated == 0) {
				logger.warn("Failed to release stock for book {} - book may not exist", bookId);
				return;
			}

			// 2. Mark as processed
			processedEventRepository.save(new ProcessedEvent(idempotencyKey, "STOCK_RELEASED", Instant.now()));

			bookMetrics.incrementStockReleased();
			logger.info("Released {} units of book {} (compensation)", quantity, bookId);
		});
	}

}
