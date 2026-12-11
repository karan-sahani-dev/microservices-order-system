package com.karan.order_service.messaging;

import com.karan.order_service.repository.OutboxEventRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

// Kafka tak pahunch chuke outbox rows sirf history hain. Retention ke baad
// unhe batches mein delete karta hai, taaki outbox_events hamesha na badhe.
// Unsent rows (published_at NULL) kabhi delete nahi hote.
@Slf4j
@Component
public class OutboxCleanup {

    private final OutboxEventRepository outboxRepository;
    private final Clock clock;
    private final Duration retention;
    private final int batchSize;

    @Autowired
    public OutboxCleanup(
            OutboxEventRepository outboxRepository,
            @Value("${app.outbox.cleanup.retention-days}") long retentionDays,
            @Value("${app.outbox.cleanup.batch-size}") int batchSize) {

        this(outboxRepository, Clock.systemUTC(), retentionDays, batchSize);
    }

    // Tests ke liye: fixed Clock aur chhota batch
    public OutboxCleanup(
            OutboxEventRepository outboxRepository,
            Clock clock,
            long retentionDays,
            int batchSize) {

        if (retentionDays < 0) {
            throw new IllegalArgumentException("Outbox retention days must not be negative");
        }
        if (batchSize <= 0) {
            throw new IllegalArgumentException("Outbox cleanup batch size must be positive");
        }

        this.outboxRepository = outboxRepository;
        this.clock = clock;
        this.retention = Duration.ofDays(retentionDays);
        this.batchSize = batchSize;
    }

    @Scheduled(
            initialDelayString = "${app.outbox.cleanup.initial-delay-ms}",
            fixedDelayString = "${app.outbox.cleanup.interval-ms}"
    )
    public void cleanUp() {
        try {
            int deleted = deletePublishedOlderThanRetention();
            if (deleted > 0) {
                log.info("Outbox cleanup deleted {} published events older than {} days",
                        deleted, retention.toDays());
            }
        } catch (Exception exception) {
            // Example: MySQL down. Agli run par dobara try hoga.
            log.warn(
                    "Outbox cleanup failed: {}",
                    NestedExceptionUtils.getMostSpecificCause(exception).getMessage()
            );
        }
    }

    // Poora batch delete hua toh aur rows ho sakte hain; agla batch.
    public int deletePublishedOlderThanRetention() {
        Instant cutoff = clock.instant().minus(retention);
        int total = 0;
        int deleted;

        do {
            deleted = outboxRepository.deletePublishedBefore(cutoff, batchSize);
            total += deleted;
        } while (deleted == batchSize);

        return total;
    }
}
