package com.nirmalks.catalog_service.book.entity;

import jakarta.persistence.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "book_embedding", uniqueConstraints = @UniqueConstraint(name = "uq_book_model_chunk", columnNames = {
		"book_id", "model_name", "chunk_index" }))
public class BookEmbedding {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "book_id", nullable = false)
	private Book book;

	@Column(name = "chunk_index", nullable = false)
	private int chunkIndex = 0;

	@Column(name = "chunk_content", nullable = false, columnDefinition = "TEXT")
	private String chunkContent;

	@Column(name = "model_name", nullable = false, length = 100)
	private String modelName = "nomic-embed-text";

	@Column(name = "book_version", nullable = false)
	private Long bookVersion = 0L;

	@CreationTimestamp
	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@UpdateTimestamp
	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public BookEmbedding() {
	}

	public BookEmbedding(Book book, int chunkIndex, String chunkContent, String modelName) {
		this.book = book;
		this.chunkIndex = chunkIndex;
		this.chunkContent = chunkContent;
		this.modelName = modelName;
	}

	public Long getId() {
		return id;
	}

	public void setId(Long id) {
		this.id = id;
	}

	public Book getBook() {
		return book;
	}

	public void setBook(Book book) {
		this.book = book;
	}

	public int getChunkIndex() {
		return chunkIndex;
	}

	public void setChunkIndex(int chunkIndex) {
		this.chunkIndex = chunkIndex;
	}

	public String getChunkContent() {
		return chunkContent;
	}

	public void setChunkContent(String chunkContent) {
		this.chunkContent = chunkContent;
	}

	public String getModelName() {
		return modelName;
	}

	public void setModelName(String modelName) {
		this.modelName = modelName;
	}

	public Long getBookVersion() {
		return bookVersion;
	}

	public void setBookVersion(Long bookVersion) {
		this.bookVersion = bookVersion;
	}

	public Instant getCreatedAt() {
		return createdAt;
	}

	public Instant getUpdatedAt() {
		return updatedAt;
	}

}
