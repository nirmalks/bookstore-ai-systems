package com.nirmalks.catalog_service.book.search;

/**
 * Shared utility for formatting and validating PostgreSQL pgvector literals.
 */
public final class EmbeddingVectorFormatter {

	private EmbeddingVectorFormatter() {
	}

	/**
	 * Formats a float vector into PostgreSQL vector literal syntax without
	 * enforcing a
	 * fixed dimension count.
	 */
	public static String format(float[] vector) {
		if (vector == null || vector.length == 0) {
			return "[]";
		}
		StringBuilder sb = new StringBuilder(vector.length * 8);
		sb.append('[');
		for (int i = 0; i < vector.length; i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(vector[i]);
		}
		sb.append(']');
		return sb.toString();
	}

	/**
	 * Validates expected dimensions and finiteness of a newly generated embedding
	 * vector,
	 * then formats it into PostgreSQL vector literal syntax.
	 */
	public static String formatAndValidate(float[] vector, int expectedDimensions) {
		if (vector == null || vector.length != expectedDimensions) {
			int actual = vector == null ? 0 : vector.length;
			throw new IllegalStateException(
					"Invalid embedding dimensions: expected " + expectedDimensions + " but got " + actual);
		}
		StringBuilder sb = new StringBuilder(vector.length * 8);
		sb.append('[');
		for (int i = 0; i < vector.length; i++) {
			float v = vector[i];
			if (!Float.isFinite(v)) {
				throw new IllegalStateException("Embedding contains non-finite value at index " + i);
			}
			if (i > 0) {
				sb.append(',');
			}
			sb.append(v);
		}
		sb.append(']');
		return sb.toString();
	}

	/**
	 * Validates a cached PostgreSQL vector literal string against expected
	 * dimensions and
	 * finite floating-point components.
	 */
	public static boolean isValidCachedVector(String literal, int expectedDimensions) {
		if (literal == null || literal.length() < 3 || literal.charAt(0) != '['
				|| literal.charAt(literal.length() - 1) != ']') {
			return false;
		}
		String body = literal.substring(1, literal.length() - 1);
		if (body.isBlank()) {
			return false;
		}
		String[] parts = body.split(",", -1);
		if (parts.length != expectedDimensions) {
			return false;
		}
		for (String part : parts) {
			try {
				float value = Float.parseFloat(part.trim());
				if (!Float.isFinite(value)) {
					return false;
				}
			} catch (NumberFormatException ex) {
				return false;
			}
		}
		return true;
	}

}
