package com.karan.order_service.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxPublisherTest {

    @Mock
    private OutboxRelay outboxRelay;

    @InjectMocks
    private OutboxPublisher publisher;

    @Test
    void publishPendingEvents_repeatsWhileBatchesAreFull() {
        when(outboxRelay.getBatchSize()).thenReturn(2);
        when(outboxRelay.publishPendingBatch()).thenReturn(2, 2, 1);

        publisher.publishPendingEvents();

        verify(outboxRelay, times(3)).publishPendingBatch();
    }

    @Test
    void publishPendingEvents_stopsAfterEmptyBatch() {
        when(outboxRelay.getBatchSize()).thenReturn(50);
        when(outboxRelay.publishPendingBatch()).thenReturn(0);

        publisher.publishPendingEvents();

        verify(outboxRelay, times(1)).publishPendingBatch();
    }

    @Test
    void publishPendingEvents_whenDatabaseFails_doesNotThrow() {
        lenient().when(outboxRelay.getBatchSize()).thenReturn(50);
        when(outboxRelay.publishPendingBatch())
                .thenThrow(new DataAccessResourceFailureException("MySQL down"));

        // Exception scheduler thread tak nahi pahunchni chahiye
        assertThatCode(publisher::publishPendingEvents).doesNotThrowAnyException();
    }
}
