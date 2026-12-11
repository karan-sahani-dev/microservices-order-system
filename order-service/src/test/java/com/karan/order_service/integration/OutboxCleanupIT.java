package com.karan.order_service.integration;

import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.messaging.OutboxCleanup;
import com.karan.order_service.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Real MySQL par: sirf retention se purane published rows delete hote hain.
class OutboxCleanupIT extends AbstractIntegrationTest {

    @Autowired
    private OutboxEventRepository outboxRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private long saveEvent(boolean published, int ageDays) {
        OutboxEvent event = new OutboxEvent(
                unknownOrderId(), "OrderPlaced", "order-placed", "key", "{}");
        if (published) {
            event.markPublished();
        }
        long id = outboxRepository.save(event).getId();

        // Hibernate ke likhe time ko hi peeche le jaate hain (timezone-safe)
        jdbcTemplate.update("""
                UPDATE outbox_events
                SET created_at = created_at - INTERVAL ? DAY,
                    published_at = published_at - INTERVAL ? DAY
                WHERE id = ?
                """, ageDays, ageDays, id);
        return id;
    }

    private boolean exists(long id) {
        return outboxRepository.existsById(id);
    }

    @Test
    void cleanup_deletesOnlyPublishedRowsOlderThanRetention() {
        long oldPublished = saveEvent(true, 10);
        long recentPublished = saveEvent(true, 1);
        long oldUnsent = saveEvent(false, 30);

        OutboxCleanup cleanup = new OutboxCleanup(outboxRepository, Clock.systemUTC(), 7, 500);
        int deleted = cleanup.deletePublishedOlderThanRetention();

        assertThat(deleted).isGreaterThanOrEqualTo(1);
        assertThat(exists(oldPublished)).isFalse();
        assertThat(exists(recentPublished)).isTrue();
        // Unsent event kitna bhi purana ho, kabhi delete nahi
        assertThat(exists(oldUnsent)).isTrue();
    }

    @Test
    void cleanup_deletesAcrossSeveralBatches() {
        List<Long> oldIds = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            oldIds.add(saveEvent(true, 10));
        }

        OutboxCleanup cleanup = new OutboxCleanup(outboxRepository, Clock.systemUTC(), 7, 2);
        int deleted = cleanup.deletePublishedOlderThanRetention();

        assertThat(deleted).isGreaterThanOrEqualTo(5);
        assertThat(oldIds).noneMatch(this::exists);
    }
}
