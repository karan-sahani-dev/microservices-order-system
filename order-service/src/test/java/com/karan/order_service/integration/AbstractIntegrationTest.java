package com.karan.order_service.integration;

import com.karan.order_service.messaging.OutboxPublisher;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.kafka.KafkaContainer;

import java.util.concurrent.atomic.AtomicLong;

// Saari IT classes same configuration use karti hain, isliye Spring context
// aur containers ek hi baar start hote hain.
@SpringBootTest(properties = {
        // ServiceConnection asli credentials deta hai; placeholder resolve karne ke liye
        "DB_PASSWORD=not-used",
        "spring.jpa.show-sql=false",
        // Schema Flyway banata hai; Hibernate sirf check kare (prod jaisa)
        "spring.jpa.hibernate.ddl-auto=validate",
        "logging.level.org.apache.kafka=WARN",
        // DLT tak pahunchne ke liye ~5 min ki jagah ~2 sec
        "app.kafka.retry.initial-interval-ms=200",
        "app.kafka.retry.max-interval-ms=500",
        "app.kafka.retry.max-elapsed-ms=2000",
        // Scheduled cleanup test ke dauraan na chale; tests khud call karte hain
        "app.outbox.cleanup.initial-delay-ms=3600000"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class AbstractIntegrationTest {

    private static final AtomicLong IDS = new AtomicLong(9_000_000);

    // Background scheduler band: tests OutboxRelay ko khud call karte hain,
    // taaki outbox rows kab publish hongi ye deterministic rahe.
    @MockitoBean
    private OutboxPublisher outboxPublisher;

    @Autowired
    private KafkaContainer kafkaContainer;

    protected KafkaTestClient kafka;

    @BeforeEach
    void setUpKafkaClient() {
        kafka = new KafkaTestClient(kafkaContainer.getBootstrapServers());
    }

    // Database IDs se takrane wale nahi; sirf "order exist nahi karta" cases ke liye
    protected static long unknownOrderId() {
        return IDS.incrementAndGet();
    }

    protected static String outcomeJson(long orderId, long productId, int quantity, long userId) {
        return "{\"orderId\":%d,\"productId\":%d,\"quantity\":%d,\"userId\":%d}"
                .formatted(orderId, productId, quantity, userId);
    }

    protected static String rejectedJson(long orderId, long productId, int quantity, long userId, String reason) {
        return "{\"orderId\":%d,\"productId\":%d,\"quantity\":%d,\"userId\":%d,\"reason\":\"%s\"}"
                .formatted(orderId, productId, quantity, userId, reason);
    }
}
