package com.karan.order_service.repository;

import com.karan.order_service.entity.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, Long> {

    // Unsent events purane se naye order mein.
    // SKIP LOCKED: doosra order-service instance same rows ko lock karke
    // dobara publish nahi karega.
    @Query(
            value = """
                    SELECT *
                    FROM outbox_events
                    WHERE published_at IS NULL
                    ORDER BY id
                    LIMIT :limit
                    FOR UPDATE SKIP LOCKED
                    """,
            nativeQuery = true
    )
    List<OutboxEvent> findUnpublishedForUpdate(@Param("limit") int limit);

    // Cleanup: cutoff se pehle publish hue events, purane se naye, ek batch.
    // published_at NULL (abhi tak unsent) wale rows kabhi match nahi hote.
    // Har call apna chhota transaction; index (published_at, id) use hota hai.
    @Modifying
    @Transactional
    @Query(
            value = """
                    DELETE FROM outbox_events
                    WHERE published_at < :cutoff
                    ORDER BY published_at, id
                    LIMIT :limit
                    """,
            nativeQuery = true
    )
    int deletePublishedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}
