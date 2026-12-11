package com.karan.inventory_service.integration;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.testcontainers.kafka.KafkaContainer;

import java.util.concurrent.atomic.AtomicLong;

// Saari IT classes same configuration use karti hain, isliye Spring context
// aur containers ek hi baar start hote hain.
@SpringBootTest(properties = {
        // ServiceConnection asli credentials deta hai; placeholder resolve karne ke liye
        "INVENTORY_DB_PASSWORD=not-used",
        "spring.jpa.show-sql=false",
        // Schema Flyway banata hai; Hibernate sirf check kare (prod jaisa)
        "spring.jpa.hibernate.ddl-auto=validate",
        "logging.level.org.apache.kafka=WARN",
        // DLT tak pahunchne ke liye ~5 min ki jagah ~2 sec
        "app.kafka.retry.initial-interval-ms=200",
        "app.kafka.retry.max-interval-ms=500",
        "app.kafka.retry.max-elapsed-ms=2000"
})
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class AbstractIntegrationTest {

    // Har test ko alag product/order IDs, taaki tests ek doosre ko affect na karein
    private static final AtomicLong IDS = new AtomicLong(10_000);

    @Autowired
    private KafkaContainer kafkaContainer;

    protected KafkaTestClient kafka;

    @BeforeEach
    void setUpKafkaClient() {
        kafka = new KafkaTestClient(kafkaContainer.getBootstrapServers());
    }

    protected static long nextId() {
        return IDS.incrementAndGet();
    }

    protected static String orderPlacedJson(long orderId, long productId, int quantity, long userId) {
        return "{\"orderId\":%d,\"productId\":%d,\"quantity\":%d,\"userId\":%d}"
                .formatted(orderId, productId, quantity, userId);
    }
}
