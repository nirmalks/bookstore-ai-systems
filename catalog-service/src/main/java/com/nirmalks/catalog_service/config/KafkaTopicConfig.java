package com.nirmalks.catalog_service.config;

import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.HashMap;
import java.util.Map;

@Configuration
public class KafkaTopicConfig {

	public static final String TOPIC_ORDER_COMPLETED_DLT = "order-completed.DLT";

	public static final String TOPIC_BOOK_EMBEDDING_EVENTS = "book-embedding-events";

	public static final String TOPIC_BOOK_EMBEDDING_EVENTS_DLT = "book-embedding-events.DLT";

	@Value("${spring.kafka.bootstrap-servers:localhost:9094}")
	private String bootstrapServers;

	@Value("${kafka.topics.order-completed-dlt.partitions:3}")
	private int partitions;

	@Value("${kafka.topics.order-completed-dlt.replication-factor:1}")
	private short replicationFactor;

	@Value("${kafka.topics.order-completed-dlt.min-in-sync-replicas:1}")
	private String minInSyncReplicas;

	@Value("${kafka.topics.order-completed-dlt.retention-ms:1209600000}")
	private String retentionMs;

	@Bean
	public KafkaAdmin kafkaAdmin() {
		Map<String, Object> configs = new HashMap<>();
		configs.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
		return new KafkaAdmin(configs);
	}

	@Bean
	public NewTopic orderCompletedDltTopic() {
		return TopicBuilder.name(TOPIC_ORDER_COMPLETED_DLT)
				.partitions(partitions)
				.replicas(replicationFactor)
				.config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, minInSyncReplicas)
				.config(TopicConfig.RETENTION_MS_CONFIG, retentionMs)
				.config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
				.build();
	}

	@Bean
	public NewTopic bookEmbeddingEventsTopic() {
		return TopicBuilder.name(TOPIC_BOOK_EMBEDDING_EVENTS)
				.partitions(partitions)
				.replicas(replicationFactor)
				.config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, minInSyncReplicas)
				.config(TopicConfig.RETENTION_MS_CONFIG, retentionMs)
				.config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
				.build();
	}

	@Bean
	public NewTopic bookEmbeddingEventsDltTopic() {
		return TopicBuilder.name(TOPIC_BOOK_EMBEDDING_EVENTS_DLT)
				.partitions(partitions)
				.replicas(replicationFactor)
				.config(TopicConfig.MIN_IN_SYNC_REPLICAS_CONFIG, minInSyncReplicas)
				.config(TopicConfig.RETENTION_MS_CONFIG, retentionMs)
				.config(TopicConfig.CLEANUP_POLICY_CONFIG, TopicConfig.CLEANUP_POLICY_DELETE)
				.build();
	}
}
