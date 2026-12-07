package com.nirmalks.catalog_service.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nirmalks.catalog_service.book.event.BookEmbeddingEvent;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.core.MicrometerProducerListener;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.serializer.JsonSerializer;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

@Configuration
public class KafkaEmbeddingProducerConfig {

	@Value("${spring.kafka.bootstrap-servers:localhost:9094}")
	private String bootstrapServers;

	@Bean
	public ProducerFactory<String, BookEmbeddingEvent> bookEmbeddingProducerFactory(ObjectMapper objectMapper,
			Optional<MeterRegistry> meterRegistry) {
		Map<String, Object> props = new HashMap<>();
		props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		props.put(ProducerConfig.ACKS_CONFIG, "all");
		props.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
		props.put(ProducerConfig.RETRIES_CONFIG, 3);

		JsonSerializer<BookEmbeddingEvent> valueSerializer = new JsonSerializer<>(objectMapper);
		valueSerializer.setAddTypeInfo(false);

		DefaultKafkaProducerFactory<String, BookEmbeddingEvent> factory = new DefaultKafkaProducerFactory<>(props,
				new StringSerializer(), valueSerializer);
		meterRegistry.ifPresent(registry -> factory.addListener(new MicrometerProducerListener<>(registry)));
		return factory;
	}

	@Bean
	public KafkaTemplate<String, BookEmbeddingEvent> bookEmbeddingKafkaTemplate(
			ProducerFactory<String, BookEmbeddingEvent> bookEmbeddingProducerFactory) {
		return new KafkaTemplate<>(bookEmbeddingProducerFactory);
	}

}
