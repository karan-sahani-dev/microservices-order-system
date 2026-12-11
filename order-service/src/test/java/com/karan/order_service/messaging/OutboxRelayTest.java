package com.karan.order_service.messaging;

import com.karan.order_service.entity.OutboxEvent;
import com.karan.order_service.repository.OutboxEventRepository;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.KafkaException;
import org.apache.kafka.common.TopicPartition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OutboxRelayTest {

    private static final int BATCH_SIZE = 50;

    @Mock
    private OutboxEventRepository outboxRepository;

    @Mock
    private KafkaTemplate<String, String> kafkaTemplate;

    private OutboxRelay relay;

    @BeforeEach
    void setUp() {
        // publish timeout 1 second, taaki timeout test jaldi khatam ho
        relay = new OutboxRelay(outboxRepository, kafkaTemplate, 1, BATCH_SIZE);
    }

    private static OutboxEvent event(long id, long orderId) {
        OutboxEvent event = new OutboxEvent(
                orderId,
                "OrderPlaced",
                "order-placed",
                String.valueOf(orderId),
                "{\"orderId\":" + orderId + "}"
        );
        ReflectionTestUtils.setField(event, "id", id);
        return event;
    }

    private static CompletableFuture<SendResult<String, String>> acknowledged(OutboxEvent event) {
        ProducerRecord<String, String> record = new ProducerRecord<>(
                event.getTopic(), event.getMessageKey(), event.getPayload());
        RecordMetadata metadata = new RecordMetadata(
                new TopicPartition(event.getTopic(), 0), 7L, 0, 0L, 0, 0);
        return CompletableFuture.completedFuture(new SendResult<>(record, metadata));
    }

    @Test
    void publishPendingBatch_whenNothingPending_returnsZero() {
        when(outboxRepository.findUnpublishedForUpdate(BATCH_SIZE)).thenReturn(List.of());

        assertThat(relay.publishPendingBatch()).isZero();
        verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void publishPendingBatch_sendsStoredPayloadAndMarksPublished() {
        OutboxEvent first = event(1L, 11L);
        OutboxEvent second = event(2L, 12L);
        when(outboxRepository.findUnpublishedForUpdate(BATCH_SIZE))
                .thenReturn(List.of(first, second));
        when(kafkaTemplate.send("order-placed", "11", "{\"orderId\":11}"))
                .thenReturn(acknowledged(first));
        when(kafkaTemplate.send("order-placed", "12", "{\"orderId\":12}"))
                .thenReturn(acknowledged(second));

        int published = relay.publishPendingBatch();

        assertThat(published).isEqualTo(2);
        assertThat(first.getPublishedAt()).isNotNull();
        assertThat(second.getPublishedAt()).isNotNull();
        assertThat(first.getAttempts()).isEqualTo(1);
    }

    @Test
    void publishPendingBatch_onSendFailure_recordsErrorAndStopsBatch() {
        OutboxEvent first = event(1L, 11L);
        OutboxEvent second = event(2L, 12L);
        when(outboxRepository.findUnpublishedForUpdate(BATCH_SIZE))
                .thenReturn(List.of(first, second));
        when(kafkaTemplate.send("order-placed", "11", "{\"orderId\":11}"))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker down")));

        int published = relay.publishPendingBatch();

        assertThat(published).isZero();
        assertThat(first.getPublishedAt()).isNull();
        assertThat(first.getAttempts()).isEqualTo(1);
        assertThat(first.getLastError()).isEqualTo("KafkaException: broker down");

        // Kafka down ho toh baaki events try nahi honge
        verify(kafkaTemplate, never()).send("order-placed", "12", "{\"orderId\":12}");
        assertThat(second.getAttempts()).isZero();
    }

    @Test
    void publishPendingBatch_whenAckTimesOut_recordsTimeout() {
        OutboxEvent first = event(1L, 11L);
        when(outboxRepository.findUnpublishedForUpdate(BATCH_SIZE)).thenReturn(List.of(first));
        // Kabhi complete na hone wala future: broker se ack nahi aaya
        when(kafkaTemplate.send("order-placed", "11", "{\"orderId\":11}"))
                .thenReturn(new CompletableFuture<>());

        int published = relay.publishPendingBatch();

        assertThat(published).isZero();
        assertThat(first.getPublishedAt()).isNull();
        assertThat(first.getLastError()).startsWith("TimeoutException");
    }

    @Test
    void publishPendingBatch_whenSendThrowsImmediately_recordsError() {
        OutboxEvent first = event(1L, 11L);
        when(outboxRepository.findUnpublishedForUpdate(BATCH_SIZE)).thenReturn(List.of(first));
        when(kafkaTemplate.send("order-placed", "11", "{\"orderId\":11}"))
                .thenThrow(new KafkaException("metadata not available"));

        assertThat(relay.publishPendingBatch()).isZero();
        assertThat(first.getLastError()).isEqualTo("KafkaException: metadata not available");
    }
}
