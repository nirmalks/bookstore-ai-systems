package com.nirmalks.catalog_service.book.summary;

import exceptions.ServiceUnavailableException;

public class BookSummaryGenerationException extends ServiceUnavailableException {

	private static final String SAFE_CLIENT_MESSAGE = "Book summary service is temporarily unavailable";

	public enum FailureReason {
		OLLAMA_ERROR("ollama_error"),
		OUTPUT_PARSE_FAILED("output_parse_failed"),
		BEAN_VALIDATION_FAILED("bean_validation_failed");

		private final String tagValue;

		FailureReason(String tagValue) {
			this.tagValue = tagValue;
		}

		public String tagValue() {
			return tagValue;
		}
	}

	private final FailureReason reason;

	public BookSummaryGenerationException(FailureReason reason) {
		super(SAFE_CLIENT_MESSAGE);
		this.reason = reason;
	}

	public BookSummaryGenerationException(FailureReason reason, Throwable cause) {
		super(SAFE_CLIENT_MESSAGE);
		initCause(cause);
		this.reason = reason;
	}

	public FailureReason getReason() {
		return reason;
	}
}
