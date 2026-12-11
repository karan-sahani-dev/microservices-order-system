package com.karan.order_service.messaging;

import com.karan.order_service.event.InventoryRejectedEvent;
import com.karan.order_service.event.InventoryReservedEvent;
import com.karan.order_service.service.OrderOutcomeService;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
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

// Ye exceptions hi KafkaConsumerConfig mein non-retryable classify hote hain.
@ExtendWith(MockitoExtension.class)
class InventoryOutcomeListenerTest {

    private static final ValidatorFactory VALIDATOR_FACTORY =
            Validation.buildDefaultValidatorFactory();

    @Mock
    private OrderOutcomeService outcomeService;

    private InventoryOutcomeListener listener;

    @BeforeEach
    void setUp() {
        Validator validator = VALIDATOR_FACTORY.getValidator();
        listener = new InventoryOutcomeListener(
                JsonMapper.builder().build(), validator, outcomeService);
    }

    @AfterAll
    static void closeFactory() {
        VALIDATOR_FACTORY.close();
    }

    @Test
    void consumeReserved_withValidEvent_confirmsOrder() throws Exception {
        listener.consumeReserved(
                "{\"orderId\":7,\"productId\":303,\"quantity\":1,\"userId\":1}");

        ArgumentCaptor<InventoryReservedEvent> captor =
                ArgumentCaptor.forClass(InventoryReservedEvent.class);
        verify(outcomeService).confirmOrder(captor.capture());
        assertThat(captor.getValue().getOrderId()).isEqualTo(7L);
        assertThat(captor.getValue().getQuantity()).isEqualTo(1);
    }

    @Test
    void consumeRejected_withValidEvent_cancelsOrder() throws Exception {
        listener.consumeRejected(
                "{\"orderId\":9,\"productId\":303,\"quantity\":999,\"userId\":1,\"reason\":\"INSUFFICIENT_STOCK\"}");

        ArgumentCaptor<InventoryRejectedEvent> captor =
                ArgumentCaptor.forClass(InventoryRejectedEvent.class);
        verify(outcomeService).cancelOrder(captor.capture());
        assertThat(captor.getValue().getReason()).isEqualTo("INSUFFICIENT_STOCK");
    }

    @Test
    void consumeReserved_withInvalidJson_throwsJacksonException() {
        assertThatThrownBy(() -> listener.consumeReserved("not-json"))
                .isInstanceOf(JacksonException.class);
        verifyNoInteractions(outcomeService);
    }

    @Test
    void consumeReserved_withNegativeOrderId_throwsValidationError() {
        assertThatThrownBy(() -> listener.consumeReserved(
                "{\"orderId\":-1,\"productId\":303,\"quantity\":1,\"userId\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("orderId");
        verifyNoInteractions(outcomeService);
    }

    @Test
    void consumeReserved_withMissingUserId_throwsValidationError() {
        assertThatThrownBy(() -> listener.consumeReserved(
                "{\"orderId\":7,\"productId\":303,\"quantity\":1}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("userId");
        verifyNoInteractions(outcomeService);
    }

    @Test
    void consumeRejected_withUnknownReason_throwsValidationError() {
        assertThatThrownBy(() -> listener.consumeRejected(
                "{\"orderId\":9,\"productId\":303,\"quantity\":1,\"userId\":1,\"reason\":\"FOO\"}"))
                .isInstanceOf(ConstraintViolationException.class)
                .hasMessageContaining("reason");
        verifyNoInteractions(outcomeService);
    }

    @Test
    void consumeReserved_withJsonNull_throwsIllegalArgument() {
        assertThatThrownBy(() -> listener.consumeReserved("null"))
                .isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(outcomeService);
    }
}
