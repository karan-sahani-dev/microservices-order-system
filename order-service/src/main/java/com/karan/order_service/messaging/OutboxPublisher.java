package com.karan.order_service.messaging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

// Har poll par pending outbox events Kafka mein bhejta hai.
// Transaction OutboxRelay (alag bean) mein hai, taaki Spring proxy
// @Transactional ko sahi se apply kare.
@Slf4j
@Component
@RequiredArgsConstructor
public class OutboxPublisher {

    private final OutboxRelay outboxRelay;

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms}")
    public void publishPendingEvents() {
        try {
            int published;

            // Poora batch gaya toh aur events ho sakte hain; turant agla batch.
            do {
                published = outboxRelay.publishPendingBatch();
            } while (published == outboxRelay.getBatchSize());

        } catch (Exception exception) {
            // Example: MySQL down. Next poll par dobara try hoga.
            log.warn(
                    "Outbox poll failed: {}",
                    NestedExceptionUtils.getMostSpecificCause(exception).getMessage()
            );
        }
    }
}
