package com.karan.notification_service.integration;

import com.karan.notification_service.service.NotificationService;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.testcontainers.kafka.KafkaContainer;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

// Real Kafka ke saath notification listeners aur DLT routing.
@SpringBootTest(properties = {
        "logging.level.org.apache.kafka=WARN",
        "app.kafka.retry.initial-interval-ms=200",
        "app.kafka.retry.max-interval-ms=500",
        "app.kafka.retry.max-elapsed-ms=2000"
})
@Import(NotificationKafkaIT.Containers.class)
class NotificationKafkaIT {

    private static final Duration WAIT = Duration.ofSeconds(30);
    private static final AtomicLong IDS = new AtomicLong(20_000);

    @TestConfiguration(proxyBeanMethods = false)
    static class Containers {

        @Bean
        @ServiceConnection
        KafkaContainer kafkaContainer() {
            return new KafkaContainer("apache/kafka:4.1.2");
        }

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
        NewTopic inventoryRejectedDltTopic() {
            return TopicBuilder.name("inventory-rejected.DLT").partitions(3).replicas(1).build();
        }

        @Bean
        NewTopic orderPlacedDltTopic() {
            return TopicBuilder.name("order-placed.DLT").partitions(3).replicas(1).build();
        }

        @Bean
        NewTopic inventoryReservedDltTopic() {
            return TopicBuilder.name("inventory-reserved.DLT").partitions(3).replicas(1).build();
        }
    }

    @MockitoSpyBean
    private NotificationService notificationService;

    @Autowired
    private KafkaContainer kafkaContainer;

    private KafkaTestClient kafka;

    @BeforeEach
    void setUp() {
        kafka = new KafkaTestClient(kafkaContainer.getBootstrapServers());
    }

    private static String eventJson(long orderId) {
        return "{\"orderId\":%d,\"productId\":303,\"quantity\":1,\"userId\":1}".formatted(orderId);
    }

    @Test
    void orderPlaced_sendsOrderReceivedNotification() {
        long orderId = IDS.incrementAndGet();

        kafka.send("order-placed", String.valueOf(orderId), eventJson(orderId));

        verify(notificationService, timeout(WAIT.toMillis()))
                .notifyOrderReceived(argThat(event -> event.getOrderId() == orderId));
    }

    @Test
    void inventoryReserved_sendsStockReservedNotification() {
        long orderId = IDS.incrementAndGet();

        kafka.send("inventory-reserved", String.valueOf(orderId), eventJson(orderId));

        verify(notificationService, timeout(WAIT.toMillis()))
                .notifyStockReserved(argThat(event -> event.getOrderId() == orderId));
    }

    @Test
    void invalidJson_goesToDltAndLaterMessagesStillArrive() {
        String badKey = "bad-json-" + IDS.incrementAndGet();
        long orderId = IDS.incrementAndGet();

        kafka.send("order-placed", badKey, "not-json");
        kafka.send("order-placed", badKey, eventJson(orderId));

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("order-placed.DLT", badKey, 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(dlt.get(0).value()).isEqualTo("not-json");
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-original-consumer-group"))
                .isEqualTo("notification-service");

        // Same key = same partition: bad record ke baad wala message bhi process hua
        verify(notificationService, timeout(WAIT.toMillis()))
                .notifyOrderReceived(argThat(event -> event.getOrderId() == orderId));
    }

    @Test
    void inventoryRejected_sendsOrderRejectedNotificationWithReason() {
        long orderId = IDS.incrementAndGet();

        kafka.send("inventory-rejected", String.valueOf(orderId),
                "{\"orderId\":%d,\"productId\":303,\"quantity\":999,\"userId\":1,\"reason\":\"INSUFFICIENT_STOCK\"}"
                        .formatted(orderId));

        verify(notificationService, timeout(WAIT.toMillis()))
                .notifyOrderRejected(argThat(event -> event.getOrderId() == orderId
                        && "INSUFFICIENT_STOCK".equals(event.getReason())));
    }

    @Test
    void invalidRejectedEvent_goesToInventoryRejectedDlt() {
        String key = "bad-rejected-" + IDS.incrementAndGet();

        kafka.send("inventory-rejected", key, "not-json");

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("inventory-rejected.DLT", key, 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(dlt.get(0).value()).isEqualTo("not-json");
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-original-consumer-group"))
                .isEqualTo("notification-service");
    }
}
