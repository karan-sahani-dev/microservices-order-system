package com.karan.order_service.entity;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OutboxEventTest {

    private OutboxEvent newEvent() {
        return new OutboxEvent(
                11L,
                "OrderPlaced",
                "order-placed",
                "11",
                "{\"orderId\":11}"
        );
    }

    @Test
    void constructor_createsUnpublishedEvent() {
        OutboxEvent event = newEvent();

        assertThat(event.getAggregateId()).isEqualTo(11L);
        assertThat(event.getEventType()).isEqualTo("OrderPlaced");
        assertThat(event.getTopic()).isEqualTo("order-placed");
        assertThat(event.getMessageKey()).isEqualTo("11");
        assertThat(event.getPayload()).isEqualTo("{\"orderId\":11}");
        assertThat(event.getCreatedAt()).isNotNull();
        assertThat(event.getPublishedAt()).isNull();
        assertThat(event.getAttempts()).isZero();
        assertThat(event.getLastError()).isNull();
    }

    @Test
    void constructor_rejectsMissingValues() {
        assertThatThrownBy(() -> new OutboxEvent(null, "OrderPlaced", "t", "k", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxEvent(0L, "OrderPlaced", "t", "k", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxEvent(1L, " ", "t", "k", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxEvent(1L, "OrderPlaced", null, "k", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxEvent(1L, "OrderPlaced", "t", "", "{}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxEvent(1L, "OrderPlaced", "t", "k", null))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void recordFailure_countsAttemptAndStoresError() {
        OutboxEvent event = newEvent();

        event.recordFailure("TimeoutException");

        assertThat(event.getAttempts()).isEqualTo(1);
        assertThat(event.getLastError()).isEqualTo("TimeoutException");
        assertThat(event.getPublishedAt()).isNull();
    }

    @Test
    void recordFailure_withBlankMessage_usesDefaultError() {
        OutboxEvent event = newEvent();

        event.recordFailure(null);
        event.recordFailure("  ");

        assertThat(event.getAttempts()).isEqualTo(2);
        assertThat(event.getLastError()).isEqualTo("Unknown publish error");
    }

    @Test
    void recordFailure_truncatesLongErrorTo500Characters() {
        OutboxEvent event = newEvent();

        event.recordFailure("x".repeat(800));

        assertThat(event.getLastError()).hasSize(500);
    }

    @Test
    void markPublished_setsTimeCountsAttemptAndClearsError() {
        OutboxEvent event = newEvent();
        event.recordFailure("broker down");

        event.markPublished();

        assertThat(event.getPublishedAt()).isNotNull();
        assertThat(event.getAttempts()).isEqualTo(2);
        assertThat(event.getLastError()).isNull();
    }
}
