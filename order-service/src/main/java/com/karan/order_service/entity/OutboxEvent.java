package com.karan.order_service.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;

// Kafka mein bhejne wala event order ke saath same MySQL transaction
// mein save hota hai. published_at NULL matlab abhi Kafka tak nahi gaya.
@Entity
@Table(
        name = "outbox_events",
        indexes = @Index(
                name = "idx_outbox_published_at",
                columnList = "published_at, id"
        )
)
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OutboxEvent {

    private static final int MAX_ERROR_LENGTH = 500;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Kis order ka event hai
    @Column(name = "aggregate_id", nullable = false, updatable = false)
    private Long aggregateId;

    @Column(name = "event_type", nullable = false, updatable = false, length = 64)
    private String eventType;

    @Column(name = "topic", nullable = false, updatable = false, length = 128)
    private String topic;

    @Column(name = "message_key", nullable = false, updatable = false, length = 64)
    private String messageKey;

    // Event ka JSON, Kafka mein as-is jayega
    @Column(name = "payload", nullable = false, updatable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "attempts", nullable = false)
    private int attempts;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    public OutboxEvent(
            Long aggregateId,
            String eventType,
            String topic,
            String messageKey,
            String payload) {

        if (aggregateId == null || aggregateId <= 0
                || isBlank(eventType) || isBlank(topic)
                || isBlank(messageKey) || isBlank(payload)) {

            throw new IllegalArgumentException(
                    "Outbox event fields must not be empty");
        }

        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.topic = topic;
        this.messageKey = messageKey;
        this.payload = payload;
        this.createdAt = Instant.now();
        this.attempts = 0;
    }

    public void markPublished() {
        this.attempts++;
        this.publishedAt = Instant.now();
        this.lastError = null;
    }

    public void recordFailure(String error) {
        this.attempts++;

        String message = (error == null || error.isBlank())
                ? "Unknown publish error"
                : error;

        this.lastError = message.length() > MAX_ERROR_LENGTH
                ? message.substring(0, MAX_ERROR_LENGTH)
                : message;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
