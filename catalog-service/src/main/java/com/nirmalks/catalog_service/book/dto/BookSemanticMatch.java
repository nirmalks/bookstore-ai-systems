package com.nirmalks.catalog_service.book.dto;

public interface BookSemanticMatch {

	Long getId();

	String getTitle();

	Double getPrice();

	Integer getStock();

	String getDescription();

	Double getSimilarity();

}
