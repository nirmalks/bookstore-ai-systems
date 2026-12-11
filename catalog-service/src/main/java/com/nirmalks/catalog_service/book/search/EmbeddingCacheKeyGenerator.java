package com.nirmalks.catalog_service.book.search;

import com.nirmalks.catalog_service.book.config.EmbeddingCacheProperties;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * Generates deterministic Redis keys scoped to model name, model revision, and
 * SHA-256 of
 * the canonicalized query.
 */
@Component
public class EmbeddingCacheKeyGenerator {

	private static final String KEY_PREFIX = "catalog:emb:v1";

	private final EmbeddingCacheProperties properties;

	public EmbeddingCacheKeyGenerator(EmbeddingCacheProperties properties) {
		this.properties = properties;
	}

	public String generateKey(String normalizedQuery) {
		String hash = sha256Hex(normalizedQuery);
		return KEY_PREFIX + ":" + properties.getModel() + ":" + properties.getRevision() + ":" + hash;
	}

	private String sha256Hex(String input) {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-256");
			byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(bytes);
		} catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
		}
	}

}
