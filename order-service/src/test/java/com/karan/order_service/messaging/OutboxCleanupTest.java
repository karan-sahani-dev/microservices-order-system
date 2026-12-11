package com.karan.order_service.messaging;

import com.karan.order_service.repository.OutboxEventRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxCleanupTest {

    private static final Instant NOW = Instant.parse("2026-12-11T10:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    private OutboxEventRepository repository;

    @Test
    void deletes_withCutoffAtNowMinusRetention() {
        OutboxCleanup cleanup = new OutboxCleanup(repository, CLOCK, 7, 500);
        when(repository.deletePublishedBefore(any(), eq(500))).thenReturn(3);

        assertThat(cleanup.deletePublishedOlderThanRetention()).isEqualTo(3);

        verify(repository).deletePublishedBefore(Instant.parse("2026-12-04T10:00:00Z"), 500);
    }

    @Test
    void deletes_repeatsWhileBatchesAreFull() {
        OutboxCleanup cleanup = new OutboxCleanup(repository, CLOCK, 7, 2);
        when(repository.deletePublishedBefore(any(), eq(2))).thenReturn(2, 2, 1);

        assertThat(cleanup.deletePublishedOlderThanRetention()).isEqualTo(5);

        verify(repository, times(3)).deletePublishedBefore(any(), eq(2));
    }

    @Test
    void deletes_stopsAfterEmptyBatch() {
        OutboxCleanup cleanup = new OutboxCleanup(repository, CLOCK, 7, 2);
        when(repository.deletePublishedBefore(any(), eq(2))).thenReturn(0);

        assertThat(cleanup.deletePublishedOlderThanRetention()).isZero();

        verify(repository, times(1)).deletePublishedBefore(any(), eq(2));
    }

    @Test
    void cleanUp_whenDatabaseFails_logsAndDoesNotThrow() {
        OutboxCleanup cleanup = new OutboxCleanup(repository, CLOCK, 7, 500);
        when(repository.deletePublishedBefore(any(), eq(500)))
                .thenThrow(new DataAccessResourceFailureException("MySQL down"));

        assertThatNoException().isThrownBy(cleanup::cleanUp);
    }

    @Test
    void constructor_rejectsNegativeRetentionAndNonPositiveBatch() {
        assertThatThrownBy(() -> new OutboxCleanup(repository, CLOCK, -1, 500))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new OutboxCleanup(repository, CLOCK, 7, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
