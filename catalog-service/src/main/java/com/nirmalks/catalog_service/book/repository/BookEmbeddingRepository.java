package com.nirmalks.catalog_service.book.repository;

import com.nirmalks.catalog_service.book.dto.BookSemanticMatch;
import com.nirmalks.catalog_service.book.entity.BookEmbedding;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public interface BookEmbeddingRepository extends JpaRepository<BookEmbedding, Long> {

	Optional<BookEmbedding> findByBookIdAndModelNameAndChunkIndex(Long bookId, String modelName, int chunkIndex);

	@Transactional
	void deleteAllByBookId(Long bookId);

	@Modifying
	@Transactional
	@Query(value = """
			INSERT INTO book_embedding (book_id, chunk_index, chunk_content, embedding, model_name)
			VALUES (:bookId, :chunkIndex, :chunkContent, CAST(:embedding AS vector), :modelName)
			ON CONFLICT (book_id, model_name, chunk_index)
			DO UPDATE SET chunk_content = EXCLUDED.chunk_content,
			              embedding = EXCLUDED.embedding,
			              updated_at = CURRENT_TIMESTAMP
			""", nativeQuery = true)
	int upsertEmbedding(@Param("bookId") Long bookId, @Param("chunkIndex") int chunkIndex,
			@Param("chunkContent") String chunkContent, @Param("embedding") String embedding,
			@Param("modelName") String modelName);

	@Modifying
	@Transactional
	@Query(value = """
			INSERT INTO book_embedding (book_id, chunk_index, chunk_content, embedding, model_name, book_version)
			VALUES (:bookId, :chunkIndex, :chunkContent, CAST(:embedding AS vector), :modelName, :bookVersion)
			ON CONFLICT (book_id, model_name, chunk_index)
			DO UPDATE SET chunk_content = EXCLUDED.chunk_content,
			              embedding = EXCLUDED.embedding,
			              book_version = EXCLUDED.book_version,
			              updated_at = CURRENT_TIMESTAMP
			WHERE book_embedding.book_version < EXCLUDED.book_version
			""", nativeQuery = true)
	int upsertEmbeddingIfNewer(@Param("bookId") Long bookId, @Param("chunkIndex") int chunkIndex,
			@Param("chunkContent") String chunkContent, @Param("embedding") String embedding,
			@Param("modelName") String modelName, @Param("bookVersion") long bookVersion);

	@Query(value = """
			SELECT b.id AS id,
			       b.title AS title,
			       b.price AS price,
			       b.stock AS stock,
			       b.description AS description,
			       (1.0 - (be.embedding <=> CAST(:queryVector AS vector))) AS similarity
			FROM book b
			JOIN book_embedding be ON b.id = be.book_id
			WHERE be.model_name = :modelName
			  AND (:inStockOnly = false OR b.stock > 0)
			  AND (CAST(:maxPrice AS numeric) IS NULL OR b.price <= CAST(:maxPrice AS numeric))
			ORDER BY be.embedding <=> CAST(:queryVector AS vector) ASC
			LIMIT :limit
			""", nativeQuery = true)
	List<BookSemanticMatch> searchSimilarBooks(@Param("queryVector") String queryVector,
			@Param("modelName") String modelName, @Param("inStockOnly") boolean inStockOnly,
			@Param("maxPrice") Double maxPrice, @Param("limit") int limit);

}
