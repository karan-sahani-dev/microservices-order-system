package com.karan.inventory_service.integration;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.config.TopicBuilder;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.kafka.KafkaContainer;
import org.testcontainers.mysql.MySQLContainer;

// Docker Compose wale hi images; har test run ke liye fresh containers.
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    @ServiceConnection
    MySQLContainer mysqlContainer() {
        return new MySQLContainer("mysql:8.4");
    }

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer("apache/kafka:4.1.2");
    }

    @Bean
    @ServiceConnection(name = "redis")
    GenericContainer<?> redisContainer() {
        return new GenericContainer<>("redis:7.4").withExposedPorts(6379);
    }

    // Production jaisa: 3 partitions, DLT bhi same partitions ke saath
    @Bean
    NewTopic orderPlacedTopic() {
        return TopicBuilder.name("order-placed").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic inventoryReservedTopic() {
        return TopicBuilder.name("inventory-reserved").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic inventoryRejectedTopic() {
        return TopicBuilder.name("inventory-rejected").partitions(3).replicas(1).build();
    }

    @Bean
    NewTopic orderPlacedDltTopic() {
        return TopicBuilder.name("order-placed.DLT").partitions(3).replicas(1).build();
    }
}
