package com.karan.notification_service.messaging;

import com.karan.notification_service.event.InventoryRejectedEvent;
import com.karan.notification_service.event.InventoryReservedEvent;
import com.karan.notification_service.event.OrderPlacedEvent;
import com.karan.notification_service.service.NotificationService;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

// Ye exceptions KafkaConsumerConfig mein non-retryable hain (seedha DLT).
@ExtendWith(MockitoExtension.class)
class NotificationEventListenerTest {

    private static final ValidatorFactory VALIDATOR_FACTORY =
            Validation.buildDefaultValidatorFactory();

    @Mock
    private NotificationService notificationService;

    private NotificationEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new NotificationEventListener(
                JsonMapper.builder().build(),
                VALIDATOR_FACTORY.getValidator(),
                notificationService
        );
    }

    @AfterAll
    static void closeFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void onOrderPlaced_withValidEvent_sendsOrderReceivedNotification() throws Exception {
        listener.onOrderPlaced("{\"orderId\":11,\"productId\":303,\"quantity\":1,\"userId\":1}");

        ArgumentCaptor<OrderPlacedEvent> captor = ArgumentCaptor.forClass(OrderPlacedEvent.class);
        verify(notificationService).notifyOrderReceived(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(11L);
        assertThat(captor.getValue().getUserId()).isEqualTo(1L);
    }

    @Test
    void onInventoryReserved_withValidEvent_sendsStockReservedNotification() throws Exception {
        listener.onInventoryReserved("{\"orderId\":11,\"productId\":303,\"quantity\":1,\"userId\":1}");

        ArgumentCaptor<InventoryReservedEvent> captor =
                ArgumentCaptor.forClass(InventoryReservedEvent.class);
        verify(notificationService).notifyStockReserved(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(11L);
        assertThat(captor.getValue().getProductId()).isEqualTo(303L);
    }

    @Test
    void onOrderPlaced_withInvalidJson_throwsJacksonException() {
        assertThatThrownBy(() -> listener.onOrderPlaced("not-json"))
                .isInstanceOf(JacksonException.class);
        verifyNoInteractions(notificationService);
    }

    @Test
    void onInventoryReserved_withInvalidJson_throwsJacksonException() {
        assertThatThrownBy(() -> listener.onInventoryReserved("{broken"))
                .isInstanceOf(JacksonException.class);
        verifyNoInteractions(notificationService);
    }

    @Test
    void onOrderPlaced_withNegativeOrderId_throwsValidationError() {
        assertThatThrownBy(() -> listener.onOrderPlaced(
                "{\"orderId\":-1,\"productId\":303,\"quantity\":1,\"userId\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("orderId");
        verifyNoInteractions(notificationService);
    }

    @Test
    void onInventoryReserved_withZeroQuantity_throwsValidationError() {
        assertThatThrownBy(() -> listener.onInventoryReserved(
                "{\"orderId\":11,\"productId\":303,\"quantity\":0,\"userId\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("quantity");
        verifyNoInteractions(notificationService);
    }

    @Test
    void onOrderPlaced_withJsonNull_throwsIllegalArgument() {
        assertThatThrownBy(() -> listener.onOrderPlaced("null"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(notificationService);
    }

    @Test
    void onInventoryRejected_withValidEvent_sendsOrderRejectedNotificationWithReason() throws Exception {
        listener.onInventoryRejected(
                "{\"orderId\":12,\"productId\":303,\"quantity\":999,\"userId\":1,\"reason\":\"INSUFFICIENT_STOCK\"}");

        ArgumentCaptor<InventoryRejectedEvent> captor =
                ArgumentCaptor.forClass(InventoryRejectedEvent.class);
        verify(notificationService).notifyOrderRejected(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(12L);
        assertThat(captor.getValue().getQuantity()).isEqualTo(999);
        assertThat(captor.getValue().getReason()).isEqualTo("INSUFFICIENT_STOCK");
    }

    @Test
    void onInventoryRejected_withInvalidJson_throwsJacksonException() {
        assertThatThrownBy(() -> listener.onInventoryRejected("not-json"))
                .isInstanceOf(JacksonException.class);
        verifyNoInteractions(notificationService);
    }

    @Test
    void onInventoryRejected_withBlankReason_throwsConstraintViolation() {
        assertThatThrownBy(() -> listener.onInventoryRejected(
                "{\"orderId\":12,\"productId\":303,\"quantity\":1,\"userId\":1,\"reason\":\" \"}"))
                .isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(notificationService);
    }

    @Test
    void onInventoryRejected_withZeroOrderId_throwsConstraintViolation() {
        assertThatThrownBy(() -> listener.onInventoryRejected(
                "{\"orderId\":0,\"productId\":303,\"quantity\":1,\"userId\":1,\"reason\":\"PRODUCT_NOT_FOUND\"}"))
                .isInstanceOf(ConstraintViolationException.class);
        verifyNoInteractions(notificationService);
    }
}
