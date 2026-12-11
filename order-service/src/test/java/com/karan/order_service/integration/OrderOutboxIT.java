package com.karan.order_service.integration;

import com.karan.order_service.entity.Order;
import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.messaging.OutboxRelay;
import com.karan.order_service.repository.OutboxEventRepository;
import com.karan.order_service.service.OrderService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Order + outbox ek transaction mein, phir relay Kafka mein bhejta hai.
class OrderOutboxIT extends AbstractIntegrationTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private OutboxRelay outboxRelay;

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private OrderService orderService;

    @Autowired
    private TransactionTemplate transactionTemplate;

    private void publishAllPending() {
        while (outboxRelay.publishPendingBatch() == outboxRelay.getBatchSize()) {
            // poora batch gaya; agla batch
        }
    }

    @Test
    void createOrder_savesOrderAndOutboxRowThenRelayPublishesPlainJson() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":1,\"productId\":303,\"quantity\":2}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn();
        long orderId = jsonMapper.readTree(result.getResponse().getContentAsString()).get("id").asLong();

        // Commit ke baad dono rows maujood; Kafka abhi tak touch nahi hua
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE id = ?", Integer.class, orderId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND published_at IS NULL",
                Integer.class, orderId)).isEqualTo(1);

        publishAllPending();

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id = ? AND published_at IS NOT NULL",
                Integer.class, orderId)).isEqualTo(1);

        List<ConsumerRecord<String, String>> records =
                kafka.readByKey("order-placed", String.valueOf(orderId), 1, Duration.ofSeconds(30));
        assertThat(records).hasSize(1);

        JsonNode event = jsonMapper.readTree(records.get(0).value());
        assertThat(event.size()).isEqualTo(4);
        assertThat(event.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(event.get("productId").asLong()).isEqualTo(303L);
        assertThat(event.get("quantity").asInt()).isEqualTo(2);
        assertThat(event.get("userId").asLong()).isEqualTo(1L);
    }

    @Test
    void concurrentRelays_lockDifferentRowsWithSkipLocked() throws Exception {
        Order first = orderService.createOrder(1L, 303L, 1);
        Order second = orderService.createOrder(1L, 303L, 1);

        try {
            transactionTemplate.executeWithoutResult(statusA -> {
                // Transaction A pehli unsent row lock karke rakhta hai
                List<Long> lockedByA = outboxRepository.findUnpublishedForUpdate(1)
                        .stream().map(OutboxEvent::getId).toList();
                assertThat(lockedByA).hasSize(1);

                // Transaction B doosre thread mein; SKIP LOCKED ki wajah se wait nahi karega
                List<Long> lockedByB = CompletableFuture.supplyAsync(() ->
                                transactionTemplate.execute(statusB ->
                                        outboxRepository.findUnpublishedForUpdate(50)
                                                .stream().map(OutboxEvent::getId).toList()))
                        .orTimeout(10, TimeUnit.SECONDS)
                        .join();

                assertThat(lockedByB).doesNotContainAnyElementsOf(lockedByA);
                assertThat(lockedByB).isNotEmpty();
            });
        } finally {
            publishAllPending();
        }

        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM outbox_events WHERE aggregate_id IN (?, ?) AND published_at IS NOT NULL",
                Integer.class, first.getId(), second.getId())).isEqualTo(2);
    }

    @Test
    void healthEndpoint_isUpWithoutDetails() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.components").doesNotExist());
    }

    @Test
    void getUnknownOrder_returns404() throws Exception {
        mockMvc.perform(get("/api/orders/{id}", unknownOrderId()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Order not found"));
    }
}
