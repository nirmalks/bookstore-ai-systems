package com.nirmalks.catalog_service.messaging;

import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import com.nirmalks.catalog_service.config.KafkaTopicConfig;
import dto.events.InvalidEventException;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.Acknowledgment;
import org.springframework.stereotype.Component;

@Component
public class BookEmbeddingConsumer {

	private static final Logger logger = LoggerFactory.getLogger(BookEmbeddingConsumer.class);

	public static final String GROUP_BOOK_EMBEDDING = "book-embedding-group";

	private final BookEmbeddingProcessor processor;

	public BookEmbeddingConsumer(BookEmbeddingProcessor processor) {
		this.processor = processor;
	}

	@KafkaListener(topics = KafkaTopicConfig.TOPIC_BOOK_EMBEDDING_EVENTS, groupId = GROUP_BOOK_EMBEDDING, containerFactory = "bookEmbeddingKafkaListenerContainerFactory", autoStartup = "${kafka.consumer.enabled:true}")
	public void consume(ConsumerRecord<String, BookEmbeddingEvent> record, Acknowledgment ack) {
		BookEmbeddingEvent event = record.value();
		logger.info("Received BookEmbeddingEvent from partition {} offset {}: key={}", record.partition(),
				record.offset(), record.key());

		validateEvent(event);

		processor.process(event);

		if (ack != null) {
			ack.acknowledge();
		}
	}

	private void validateEvent(BookEmbeddingEvent event) {
		if (event == null || event.eventId() == null || event.eventId().isBlank() || event.bookId() == null
				|| event.bookVersion() == null || event.action() == null) {
			throw new InvalidEventException("Invalid BookEmbeddingEvent payload: " + event);
		}
	}

}
