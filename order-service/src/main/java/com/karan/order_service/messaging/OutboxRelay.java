package com.karan.order_service.messaging;

import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.repository.OutboxEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
public class OutboxRelay {

    private final OutboxEventRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final long publishTimeoutSeconds;
    private final int batchSize;

    public OutboxRelay(
            OutboxEventRepository outboxRepository,
            KafkaTemplate<String, String> kafkaTemplate,
            @Value("${app.kafka.publish-timeout-seconds}") long publishTimeoutSeconds,
            @Value("${app.outbox.batch-size}") int batchSize) {

        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.publishTimeoutSeconds = publishTimeoutSeconds;
        this.batchSize = batchSize;
    }

    public int getBatchSize() {
        return batchSize;
    }

    // Ek batch publish karta hai aur published events ki count return karta hai.
    // Rows transaction ke end tak locked rehti hain. Kafka ack ke baad
    // commit fail ho toh event dobara jayega (at-least-once delivery).
    @Transactional
    public int publishPendingBatch() {

        List<OutboxEvent> events =
                outboxRepository.findUnpublishedForUpdate(batchSize);

        int published = 0;

        for (OutboxEvent event : events) {
            try {
                SendResult<String, String> result = kafkaTemplate
                        .send(event.getTopic(), event.getMessageKey(), event.getPayload())
                        .get(publishTimeoutSeconds, TimeUnit.SECONDS);

                event.markPublished();
                published++;

                log.info(
                        "Outbox event published: id={}, type={}, orderId={}, topic={}, partition={}, offset={}",
                        event.getId(),
                        event.getEventType(),
                        event.getAggregateId(),
                        result.getRecordMetadata().topic(),
                        result.getRecordMetadata().partition(),
                        result.getRecordMetadata().offset()
                );

            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                event.recordFailure("Interrupted while publishing");
                break;

            } catch (Exception exception) {
                Throwable cause =
                        NestedExceptionUtils.getMostSpecificCause(exception);

                // Kuch Kafka exceptions (jaise TimeoutException) ka message null hota hai.
                String reason = cause.getMessage() != null
                        ? cause.getClass().getSimpleName() + ": " + cause.getMessage()
                        : cause.getClass().getSimpleName();

                // Kafka unavailable ho toh baaki batch bhi fail hoga;
                // isliye yahin ruk kar next poll par retry karenge.
                event.recordFailure(reason);

                log.warn(
                        "Outbox publish failed: id={}, orderId={}, attempts={}, reason={}",
                        event.getId(),
                        event.getAggregateId(),
                        event.getAttempts(),
                        reason
                );
                break;
            }
        }

        return published;
    }
}
