package com.karan.inventory_service.messaging;

import com.karan.inventory_service.entity.InventoryReservation;
import com.karan.inventory_service.event.InventoryRejectedEvent;
import com.karan.inventory_service.event.InventoryReservedEvent;
import com.karan.inventory_service.event.OrderPlacedEvent;
import com.karan.inventory_service.service.InventoryReservationService;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.apache.kafka.common.KafkaException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderPlacedListenerTest {

    private static final String VALID_ORDER =
            "{\"orderId\":7,\"productId\":303,\"quantity\":2,\"userId\":1}";

    private static final ValidatorFactory VALIDATOR_FACTORY =
            Validation.buildDefaultValidatorFactory();

    @Mock
    private InventoryReservationService reservationService;

    @Mock
    private InventoryEventPublisher eventPublisher;

    private OrderPlacedListener listener;

    @BeforeEach
    void setUp() {
        listener = new OrderPlacedListener(
                JsonMapper.builder().build(),
                VALIDATOR_FACTORY.getValidator(),
                reservationService,
                eventPublisher
        );
        ReflectionTestUtils.setField(listener, "publishTimeoutSeconds", 1L);
    }

    @AfterAll
    static void closeFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void consume_reservedOutcome_publishesInventoryReserved() throws Exception {
        InventoryReservation reservation = new InventoryReservation(7L, 303L, 2, 1L);
        reservation.markReserved();
        when(reservationService.reserveForOrder(any(OrderPlacedEvent.class))).thenReturn(reservation);
        when(eventPublisher.publish(any(InventoryReservedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        listener.consume(VALID_ORDER);

        ArgumentCaptor<InventoryReservedEvent> captor =
                ArgumentCaptor.forClass(InventoryReservedEvent.class);
        verify(eventPublisher).publish(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(7L);
        assertThat(captor.getValue().getProductId()).isEqualTo(303L);
        assertThat(captor.getValue().getQuantity()).isEqualTo(2);
        assertThat(captor.getValue().getUserId()).isEqualTo(1L);
        verify(eventPublisher, never()).publish(any(InventoryRejectedEvent.class));
    }

    @Test
    void consume_rejectedOutcome_publishesInventoryRejectedWithReason() throws Exception {
        InventoryReservation reservation = new InventoryReservation(7L, 303L, 2, 1L);
        reservation.markRejected("INSUFFICIENT_STOCK");
        when(reservationService.reserveForOrder(any(OrderPlacedEvent.class))).thenReturn(reservation);
        when(eventPublisher.publish(any(InventoryRejectedEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(null));

        listener.consume(VALID_ORDER);

        ArgumentCaptor<InventoryRejectedEvent> captor =
                ArgumentCaptor.forClass(InventoryRejectedEvent.class);
        verify(eventPublisher).publish(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(7L);
        assertThat(captor.getValue().getReason()).isEqualTo("INSUFFICIENT_STOCK");
        verify(eventPublisher, never()).publish(any(InventoryReservedEvent.class));
    }

    @Test
    void consume_pendingOutcome_throwsWithoutPublishing() {
        when(reservationService.reserveForOrder(any(OrderPlacedEvent.class)))
                .thenReturn(new InventoryReservation(7L, 303L, 2, 1L));

        assertThatThrownBy(() -> listener.consume(VALID_ORDER))
                .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(eventPublisher);
    }

    @Test
    void consume_whenPublishFails_throwsSoKafkaRetries() {
        InventoryReservation reservation = new InventoryReservation(7L, 303L, 2, 1L);
        reservation.markReserved();
        when(reservationService.reserveForOrder(any(OrderPlacedEvent.class))).thenReturn(reservation);
        when(eventPublisher.publish(any(InventoryReservedEvent.class)))
                .thenReturn(CompletableFuture.failedFuture(new KafkaException("broker down")));

        assertThatThrownBy(() -> listener.consume(VALID_ORDER))
                .isInstanceOf(ExecutionException.class)
                .hasCauseInstanceOf(KafkaException.class);
    }

    @Test
    void consume_withInvalidJson_throwsJacksonException() {
        assertThatThrownBy(() -> listener.consume("not-json"))
                .isInstanceOf(JacksonException.class);
        verifyNoInteractions(reservationService, eventPublisher);
    }

    @Test
    void consume_withNegativeOrderId_throwsValidationError() {
        assertThatThrownBy(() -> listener.consume(
                "{\"orderId\":-1,\"productId\":303,\"quantity\":1,\"userId\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("orderId");
        verifyNoInteractions(reservationService, eventPublisher);
    }

    @Test
    void consume_withMissingQuantity_throwsValidationError() {
        assertThatThrownBy(() -> listener.consume(
                "{\"orderId\":7,\"productId\":303,\"userId\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("quantity");
        verifyNoInteractions(reservationService, eventPublisher);
    }
}
