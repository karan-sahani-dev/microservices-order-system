package com.karan.order_service.integration;

import com.karan.order_service.entity.Order;
import com.karan.order_service.entity.OrderStatus;
import com.karan.order_service.exception.OrderNotYetAvailableException;
import com.karan.order_service.exception.OrderStatusConflictException;
import com.karan.order_service.repository.OrderRepository;
import com.karan.order_service.service.OrderService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

// Inventory outcome events -> order status, aur DLT routing.
class InventoryOutcomeKafkaIT extends AbstractIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    @Autowired
    private OrderService orderService;

    @Autowired
    private OrderRepository orderRepository;

    private OrderStatus statusOf(long orderId) {
        return orderRepository.findById(orderId).orElseThrow().getStatus();
    }

    private void awaitStatus(long orderId, OrderStatus expected) {
        await().atMost(WAIT).untilAsserted(() ->
                assertThat(statusOf(orderId)).isEqualTo(expected));
    }

    @Test
    void reservedOutcome_confirmsOrder() {
        Order order = orderService.createOrder(1L, 303L, 2);

        kafka.send("inventory-reserved", order.getId().toString(),
                outcomeJson(order.getId(), 303L, 2, 1L));

        awaitStatus(order.getId(), OrderStatus.CONFIRMED);
    }

    @Test
    void rejectedOutcome_cancelsOrder() {
        Order order = orderService.createOrder(1L, 303L, 999);

        kafka.send("inventory-rejected", order.getId().toString(),
                rejectedJson(order.getId(), 303L, 999, 1L, "INSUFFICIENT_STOCK"));

        awaitStatus(order.getId(), OrderStatus.CANCELLED);
    }

    @Test
    void rejectionForConfirmedOrder_goesToDltImmediatelyAndKeepsStatus() {
        Order order = orderService.createOrder(1L, 303L, 1);
        String key = order.getId().toString();
        kafka.send("inventory-reserved", key, outcomeJson(order.getId(), 303L, 1, 1L));
        awaitStatus(order.getId(), OrderStatus.CONFIRMED);

        kafka.send("inventory-rejected", key,
                rejectedJson(order.getId(), 303L, 1, 1L, "INSUFFICIENT_STOCK"));

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("inventory-rejected.DLT", key, 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-exception-cause-fqcn"))
                .isEqualTo(OrderStatusConflictException.class.getName());
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-original-consumer-group"))
                .isEqualTo("order-service");
        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void outcomeWithDifferentQuantity_goesToDltAndKeepsPending() {
        Order order = orderService.createOrder(1L, 303L, 1);
        String key = order.getId().toString();

        kafka.send("inventory-reserved", key, outcomeJson(order.getId(), 303L, 99, 1L));

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("inventory-reserved.DLT", key, 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-exception-cause-fqcn"))
                .isEqualTo(IllegalArgumentException.class.getName());
        assertThat(statusOf(order.getId())).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void invalidJson_goesToDltWithOriginalText() {
        String key = "bad-json-" + unknownOrderId();

        kafka.send("inventory-reserved", key, "not-json");

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("inventory-reserved.DLT", key, 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(dlt.get(0).value()).isEqualTo("not-json");
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-original-topic"))
                .isEqualTo("inventory-reserved");
    }

    @Test
    void outcomeForOrderThatNeverExists_isRetriedThenSentToDlt() {
        long orderId = unknownOrderId();
        String key = String.valueOf(orderId);
        long start = System.nanoTime();

        kafka.send("inventory-reserved", key, outcomeJson(orderId, 303L, 1, 1L));

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("inventory-reserved.DLT", key, 1, WAIT);
        Duration elapsed = Duration.ofNanos(System.nanoTime() - start);

        assertThat(dlt).hasSize(1);
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-exception-cause-fqcn"))
                .isEqualTo(OrderNotYetAvailableException.class.getName());
        // Retry hua (test config: ~2 sec backoff), turant DLT nahi
        assertThat(elapsed).isGreaterThanOrEqualTo(Duration.ofSeconds(1));
    }
}
