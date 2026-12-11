package com.karan.order_service.service;

import com.karan.order_service.entity.Order;
import com.karan.order_service.entity.OrderStatus;
import com.karan.order_service.event.InventoryRejectedEvent;
import com.karan.order_service.event.InventoryReservedEvent;
import com.karan.order_service.exception.OrderNotYetAvailableException;
import com.karan.order_service.exception.OrderStatusConflictException;
import com.karan.order_service.repository.OrderRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderOutcomeServiceTest {

    @Mock
    private OrderRepository orderRepository;

    @InjectMocks
    private OrderOutcomeService outcomeService;

    private static InventoryReservedEvent reserved(long orderId, long productId, int quantity, long userId) {
        InventoryReservedEvent event = new InventoryReservedEvent();
        event.setOrderId(orderId);
        event.setProductId(productId);
        event.setQuantity(quantity);
        event.setUserId(userId);
        return event;
    }

    private static InventoryRejectedEvent rejected(long orderId, long productId, int quantity, long userId) {
        InventoryRejectedEvent event = new InventoryRejectedEvent();
        event.setOrderId(orderId);
        event.setProductId(productId);
        event.setQuantity(quantity);
        event.setUserId(userId);
        event.setReason("INSUFFICIENT_STOCK");
        return event;
    }

    @Test
    void confirmOrder_withMatchingDetails_confirms() {
        Order order = new Order(1L, 303L, 2);
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        outcomeService.confirmOrder(reserved(7L, 303L, 2, 1L));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cancelOrder_withMatchingDetails_cancels() {
        Order order = new Order(1L, 303L, 2);
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        outcomeService.cancelOrder(rejected(7L, 303L, 2, 1L));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void confirmOrder_whenOrderNotCommittedYet_throwsRetryableException() {
        when(orderRepository.findByIdForUpdate(10L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> outcomeService.confirmOrder(reserved(10L, 303L, 1, 1L)))
                .isInstanceOf(OrderNotYetAvailableException.class)
                .hasMessageContaining("10");
    }

    @Test
    void confirmOrder_withDifferentQuantity_throwsIllegalArgument() {
        Order order = new Order(1L, 303L, 1);
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> outcomeService.confirmOrder(reserved(7L, 303L, 99, 1L)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("conflicts");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void cancelOrder_withDifferentProductOrUser_throwsIllegalArgument() {
        Order order = new Order(1L, 303L, 1);
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> outcomeService.cancelOrder(rejected(7L, 404L, 1, 1L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> outcomeService.cancelOrder(rejected(7L, 303L, 1, 2L)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    void cancelOrder_whenAlreadyConfirmed_throwsConflict() {
        Order order = new Order(1L, 303L, 1);
        order.confirm();
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        assertThatThrownBy(() -> outcomeService.cancelOrder(rejected(7L, 303L, 1, 1L)))
                .isInstanceOf(OrderStatusConflictException.class);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void confirmOrder_replayOfSameOutcome_keepsConfirmed() {
        Order order = new Order(1L, 303L, 1);
        order.confirm();
        when(orderRepository.findByIdForUpdate(7L)).thenReturn(Optional.of(order));

        outcomeService.confirmOrder(reserved(7L, 303L, 1, 1L));

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }
}
