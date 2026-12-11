package com.karan.order_service.entity;

import com.karan.order_service.exception.OrderStatusConflictException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderTest {

    @Test
    void constructor_setsPendingStatusAndCreationTime() {
        Order order = new Order(1L, 303L, 2);

        assertThat(order.getUserId()).isEqualTo(1L);
        assertThat(order.getProductId()).isEqualTo(303L);
        assertThat(order.getQuantity()).isEqualTo(2);
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(order.getCreatedAt()).isNotNull();
    }

    @Test
    void constructor_rejectsInvalidValues() {
        assertThatThrownBy(() -> new Order(null, 303L, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Order(0L, 303L, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Order(1L, null, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Order(1L, -5L, 1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Order(1L, 303L, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void confirm_whenPending_setsConfirmed() {
        Order order = new Order(1L, 303L, 1);

        order.confirm();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cancel_whenPending_setsCancelled() {
        Order order = new Order(1L, 303L, 1);

        order.cancel();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void confirm_whenAlreadyConfirmed_isHarmlessReplay() {
        Order order = new Order(1L, 303L, 1);
        order.confirm();

        order.confirm();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void cancel_whenAlreadyCancelled_isHarmlessReplay() {
        Order order = new Order(1L, 303L, 1);
        order.cancel();

        order.cancel();

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }

    @Test
    void cancel_whenConfirmed_throwsConflict() {
        Order order = new Order(1L, 303L, 1);
        order.confirm();

        assertThatThrownBy(order::cancel)
                .isInstanceOf(OrderStatusConflictException.class)
                .hasMessageContaining("CONFIRMED to CANCELLED");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }

    @Test
    void confirm_whenCancelled_throwsConflict() {
        Order order = new Order(1L, 303L, 1);
        order.cancel();

        assertThatThrownBy(order::confirm)
                .isInstanceOf(OrderStatusConflictException.class)
                .hasMessageContaining("CANCELLED to CONFIRMED");
        assertThat(order.getStatus()).isEqualTo(OrderStatus.CANCELLED);
    }
}
