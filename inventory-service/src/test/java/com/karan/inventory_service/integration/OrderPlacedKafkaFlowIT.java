package com.karan.inventory_service.integration;

import com.karan.inventory_service.service.InventoryService;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// OrderPlaced -> reservation -> reserved/rejected event, aur DLT routing.
class OrderPlacedKafkaFlowIT extends AbstractIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(30);

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Autowired
    private InventoryService inventoryService;

    @Test
    void orderWithStock_publishesInventoryReservedAndReservesStock() {
        long productId = nextId();
        long orderId = nextId();
        inventoryService.addStock(productId, 5);

        kafka.send("order-placed", String.valueOf(orderId), orderPlacedJson(orderId, productId, 2, 1));

        List<ConsumerRecord<String, String>> records =
                kafka.readByKey("inventory-reserved", String.valueOf(orderId), 1, WAIT);
        assertThat(records).hasSize(1);

        JsonNode event = jsonMapper.readTree(records.get(0).value());
        assertThat(event.get("orderId").asLong()).isEqualTo(orderId);
        assertThat(event.get("productId").asLong()).isEqualTo(productId);
        assertThat(event.get("quantity").asInt()).isEqualTo(2);
        assertThat(event.get("userId").asLong()).isEqualTo(1L);

        assertThat(inventoryService.getInventory(productId).getReservedQuantity()).isEqualTo(2);
    }

    @Test
    void orderWithoutEnoughStock_publishesRejectedWithInsufficientStock() {
        long productId = nextId();
        long orderId = nextId();
        inventoryService.addStock(productId, 1);

        kafka.send("order-placed", String.valueOf(orderId), orderPlacedJson(orderId, productId, 5, 1));

        List<ConsumerRecord<String, String>> records =
                kafka.readByKey("inventory-rejected", String.valueOf(orderId), 1, WAIT);
        assertThat(records).hasSize(1);
        assertThat(jsonMapper.readTree(records.get(0).value()).get("reason").asString())
                .isEqualTo("INSUFFICIENT_STOCK");
        assertThat(inventoryService.getInventory(productId).getReservedQuantity()).isZero();
    }

    @Test
    void orderForUnknownProduct_publishesRejectedWithProductNotFound() {
        long orderId = nextId();

        kafka.send("order-placed", String.valueOf(orderId), orderPlacedJson(orderId, nextId(), 1, 1));

        List<ConsumerRecord<String, String>> records =
                kafka.readByKey("inventory-rejected", String.valueOf(orderId), 1, WAIT);
        assertThat(records).hasSize(1);
        assertThat(jsonMapper.readTree(records.get(0).value()).get("reason").asString())
                .isEqualTo("PRODUCT_NOT_FOUND");
    }

    @Test
    void replayedOrder_republishesOutcomeWithoutReservingTwice() {
        long productId = nextId();
        long orderId = nextId();
        inventoryService.addStock(productId, 10);
        String message = orderPlacedJson(orderId, productId, 3, 1);

        kafka.send("order-placed", String.valueOf(orderId), message);
        assertThat(kafka.readByKey("inventory-reserved", String.valueOf(orderId), 1, WAIT)).hasSize(1);

        kafka.send("order-placed", String.valueOf(orderId), message);
        assertThat(kafka.readByKey("inventory-reserved", String.valueOf(orderId), 2, WAIT)).hasSize(2);

        assertThat(inventoryService.getInventory(productId).getReservedQuantity()).isEqualTo(3);
    }

    @Test
    void invalidJson_goesToDltImmediatelyWithOriginalText() {
        String key = "bad-json-" + nextId();

        kafka.send("order-placed", key, "not-json");

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("order-placed.DLT", key, 1, WAIT);
        assertThat(dlt).hasSize(1);

        ConsumerRecord<String, String> record = dlt.get(0);
        assertThat(record.value()).isEqualTo("not-json");
        assertThat(KafkaTestClient.header(record, "kafka_dlt-original-consumer-group"))
                .isEqualTo("inventory-service");
        assertThat(KafkaTestClient.header(record, "kafka_dlt-original-topic"))
                .isEqualTo("order-placed");
        assertThat(KafkaTestClient.header(record, "kafka_dlt-exception-cause-fqcn"))
                .contains("jackson");
    }

    @Test
    void replayWithConflictingDetails_goesToDltAndKeepsStock() {
        long productId = nextId();
        long orderId = nextId();
        inventoryService.addStock(productId, 10);

        kafka.send("order-placed", String.valueOf(orderId), orderPlacedJson(orderId, productId, 1, 1));
        assertThat(kafka.readByKey("inventory-reserved", String.valueOf(orderId), 1, WAIT)).hasSize(1);

        String conflicting = orderPlacedJson(orderId, productId, 9, 1);
        kafka.send("order-placed", String.valueOf(orderId), conflicting);

        List<ConsumerRecord<String, String>> dlt =
                kafka.readByKey("order-placed.DLT", String.valueOf(orderId), 1, WAIT);
        assertThat(dlt).hasSize(1);
        assertThat(dlt.get(0).value()).isEqualTo(conflicting);
        assertThat(KafkaTestClient.header(dlt.get(0), "kafka_dlt-exception-cause-fqcn"))
                .isEqualTo(IllegalArgumentException.class.getName());

        assertThat(inventoryService.getInventory(productId).getReservedQuantity()).isEqualTo(1);
    }
}
